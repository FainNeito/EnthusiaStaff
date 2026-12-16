package net.enthusia.staff.velocity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import net.enthusia.staff.domain.report.ReportReasonLabel;

@FunctionalInterface
interface DiscordWebhookTransport {
    Delivery send(DiscordWebhookRoute route, String content);

    default Delivery send(DiscordWebhookRoute route, String content, boolean allowRolePing) {
        return send(route, content);
    }

    record Delivery(boolean success, String errorCode) {
        public Delivery {
            if (errorCode == null || errorCode.isBlank()) {
                throw new IllegalArgumentException("Discord delivery error code is required");
            }
        }

        static Delivery delivered() {
            return new Delivery(true, "NONE");
        }

        static Delivery failed(String errorCode) {
            return new Delivery(false, errorCode);
        }
    }

    final class Jdk implements DiscordWebhookTransport, AutoCloseable {
        private static final int HTTP_SUCCESS_MINIMUM = 200;
        private static final int HTTP_REDIRECT_MINIMUM = 300;
        private static final int HTTP_CLIENT_ERROR_MINIMUM = 400;
        private static final int HTTP_TOO_MANY_REQUESTS = 429;
        private static final int HTTP_SERVER_ERROR_MINIMUM = 500;
        private static final String ALERTS_DESTINATION = "alerts";

        @FunctionalInterface
        interface HttpExchange {
            int post(URI endpoint, Duration timeout, String body) throws IOException, InterruptedException;
        }

        private final Duration requestTimeout;
        private final ObjectMapper json;
        private final HttpExchange exchange;
        private final Runnable closeAction;
        private final String alertRoleId;

        Jdk(Duration requestTimeout) {
            this(requestTimeout, createClient(requestTimeout));
        }

        private Jdk(Duration requestTimeout, HttpClient client) {
            this(requestTimeout, exchangeFor(client), client::close,
                    System.getProperty("enthusiastaff.discord.alertRoleId", ""));
        }

        Jdk(Duration requestTimeout, HttpExchange exchange) {
            this(requestTimeout, exchange, () -> { }, "");
        }

        Jdk(Duration requestTimeout, HttpExchange exchange, String alertRoleId) {
            this(requestTimeout, exchange, () -> { }, alertRoleId);
        }

        private Jdk(Duration requestTimeout, HttpExchange exchange, Runnable closeAction, String alertRoleId) {
            if (requestTimeout == null || requestTimeout.isZero() || requestTimeout.isNegative()
                    || exchange == null || closeAction == null) {
                throw new IllegalArgumentException("Discord request timeout and HTTP exchange must be valid");
            }
            this.requestTimeout = requestTimeout;
            this.json = new ObjectMapper();
            this.exchange = exchange;
            this.closeAction = closeAction;
            if (alertRoleId == null || (!alertRoleId.isEmpty()
                    && !alertRoleId.matches("[1-9][0-9]{16,19}"))) {
                throw new IllegalArgumentException("Discord alert role ID must be a valid snowflake or disabled");
            }
            if (!alertRoleId.isEmpty()) {
                try {
                    Long.parseUnsignedLong(alertRoleId);
                } catch (NumberFormatException invalid) {
                    throw new IllegalArgumentException("Discord alert role ID is out of range", invalid);
                }
            }
            this.alertRoleId = alertRoleId;
        }

        private static final String FIELD_NAME = "name";

        private static final String INLINE_FIELD = "inline";

        @Override
        public Delivery send(DiscordWebhookRoute route, String content) {
            return send(route, content, true);
        }

        @Override
        public Delivery send(DiscordWebhookRoute route, String content, boolean allowRolePing) {
            if (route == null || content == null || content.isBlank()) {
                return Delivery.failed("INVALID_DELIVERY_INPUT");
            }
            try {
                ObjectNode body = buildEmbedBody(route, content, allowRolePing);
                int statusCode = exchange.post(
                        route.endpoint(),
                        requestTimeout,
                        json.writeValueAsString(body)
                );
                return classify(statusCode);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return Delivery.failed("INTERRUPTED");
            } catch (IOException | RuntimeException exception) {
                return Delivery.failed("IO_OR_ENCODING_FAILURE");
            }
        }

        /**
         * Existing durable destination routing remains authoritative; presentation alone
         * cannot introduce new destinations or mass mentions; an explicit role ping
         * is allowed only for the private alerts destination and a configured role.
         */
        private ObjectNode buildEmbedBody(DiscordWebhookRoute route, String rendered, boolean allowRolePing) {
            String[] lines = rendered.split("\\n");
            ObjectNode body = json.createObjectNode();
            ObjectNode mentions = body.putObject("allowed_mentions");
            mentions.putArray("parse");
            appendConfiguredStaffRoleMention(body, mentions, route, allowRolePing);
            var embeds = body.putArray("embeds");
            ObjectNode embed = embeds.addObject();
            if ("punishments".equals(route.destination())) {
                buildPunishmentEmbed(embed, lines);
                return body;
            }
            if ("reports".equals(route.destination())) {
                buildReportEmbed(embed, lines);
                return body;
            }
            embed.put("title", prettyTitle(lines[0]));
            embed.put("color", color(route.destination()));
            var fields = embed.putArray("fields");
            for (int index = 1; index < lines.length; index++) {
                int separator = lines[index].indexOf('=');
                if (separator < 1 || fields.size() >= 20) {
                    continue;
                }
                String name = lines[index].substring(0, separator);
                String value = lines[index].substring(separator + 1);
                if (!name.matches("[a-zA-Z][a-zA-Z0-9_-]{0,63}") || value.isBlank()) {
                    continue;
                }
                ObjectNode field = fields.addObject();
                field.put(FIELD_NAME, prettyTitle(name));
                field.put("value", value.length() > 950 ? value.substring(0, 949) + "…" : value);
                field.put(INLINE_FIELD, isCompact(name));
            }
            return body;
        }

        private static void buildReportEmbed(ObjectNode embed, String[] lines) {
            String eventType = lines[0];
            embed.put("title", reportTitle(eventType));
            embed.put("color", reportColor(eventType));
            var fields = embed.putArray("fields");
            StringBuilder footer = new StringBuilder("Private staff report • Investigation lead, not proof");
            for (int index = 1; index < lines.length; index++) {
                int separator = lines[index].indexOf('=');
                if (separator < 1 || separator == lines[index].length() - 1) {
                    continue;
                }
                String name = lines[index].substring(0, separator);
                String value = lines[index].substring(separator + 1);
                if ("reportId".equals(name)) {
                    footer.append(" • Report ").append(value);
                } else if ("targetName".equals(name)) {
                    embed.putObject("author").put(FIELD_NAME, value);
                } else {
                    addReportDetail(embed, fields, name, value, eventType);
                }
            }
            embed.putObject("footer").put("text", footer.toString());
        }

        private static void addReportDetail(ObjectNode embed, ArrayNode fields, String name, String value,
                String eventType) {
            switch (name) {
                case "reason" -> embed.put("description", value);
                case "reporterName" -> addReportField(fields, "Reported by", value);
                case "serverId" -> addReportField(fields, "Server", value);
                case "actor" -> addReportField(fields, reportStaffLabel(eventType), value);
                case "avatarId" -> addPlayerAvatar(embed, value);
                case "when" -> addEventTimestamp(embed, value);
                default -> { }
            }
        }

        private static void addReportField(ArrayNode fields, String label, String value) {
            fields.addObject().put("name", label).put("value", value).put("inline", true);
        }

        private static String reportStaffLabel(String eventType) {
            return switch (eventType) {
                case "REPORT_CLAIMED" -> "Claimed by";
                case "REPORT_AWAITING_REVIEW" -> "Sent for review by";
                case "REPORT_CLOSED", "REPORT_NO_VIOLATION" -> "Closed by";
                default -> "Updated by";
            };
        }

        private static void buildPunishmentEmbed(ObjectNode embed, String[] lines) {
            String eventType = lines[0];
            embed.put("title", punishmentTitle(eventType));
            embed.put("color", punishmentColor(eventType));
            embed.putObject("footer").put("text", "Enthusia • In-game punishments");
            var fields = embed.putArray("fields");
            for (int index = 1; index < lines.length; index++) {
                int separator = lines[index].indexOf('=');
                if (separator < 1 || separator == lines[index].length() - 1) {
                    continue;
                }
                String value = lines[index].substring(separator + 1);
                addPunishmentValue(embed, fields, lines[index].substring(0, separator), value, eventType);
            }
        }

        private static void addPunishmentValue(ObjectNode embed, ArrayNode fields, String name, String value, String eventType) {
            switch (name) {
                case "player" -> embed.putObject("author").put(FIELD_NAME, value);
                case "reason" -> embed.put("description", value);
                case "outcome" -> fields.addObject()
                        .put(FIELD_NAME, "Outcome").put("value", value).put(INLINE_FIELD, true);
                case "actor" -> fields.addObject()
                        .put(FIELD_NAME, punishmentStaffLabel(eventType)).put("value", value).put(INLINE_FIELD, true);
                case "ends" -> addExpirationField(fields, value);
                case "avatarId" -> addPlayerAvatar(embed, value);
                case "when" -> addEventTimestamp(embed, value);
                default -> { }
            }
        }

        private static String punishmentStaffLabel(String eventType) {
            return switch (eventType) {
                case "PUNISHMENT_CREATED" -> "Issued by";
                case "PUNISHMENT_REQUEST_SUBMITTED" -> "Submitted by";
                default -> "Staff";
            };
        }

        private static String punishmentTitle(String eventType) {
            return switch (eventType) {
                case "PUNISHMENT_CREATED" -> "Punishment issued";
                case "PUNISHMENT_REQUEST_SUBMITTED" -> "Punishment request submitted";
                case "PUNISHMENT_REQUEST_CLAIMED" -> "Punishment request claimed";
                case "PUNISHMENT_REQUEST_APPROVED" -> "Punishment request approved";
                case "PUNISHMENT_REQUEST_DENIED" -> "Punishment request denied";
                case "PUNISHMENT_REQUEST_EXPIRED" -> "Punishment request expired";
                case "PUNISHMENT_REQUEST_FULFILLED_EXTERNALLY" -> "Punishment request fulfilled externally";
                case "PLAYER_FROZEN" -> "Player frozen";
                case "PLAYER_UNFROZEN" -> "Player unfrozen";
                case "SANCTION_CHANGED" -> "Punishment updated";
                case "SANCTION_INHERITED" -> "Punishment inherited";
                case "ALT_SANCTION_EXEMPTION" -> "Punishment exemption";
                default -> ReportReasonLabel.display(eventType);
            };
        }

        private static void addPlayerAvatar(ObjectNode embed, String id) {
            if (id.matches("[0-9a-f]{32}")) {
                embed.putObject("thumbnail").put("url", "https://mc-heads.net/avatar/" + id + "/64");
            }
        }

        private static void addExpirationField(ArrayNode fields, String raw) {
            try {
                long epochSeconds = Instant.parse(raw).getEpochSecond();
                fields.addObject().put(FIELD_NAME, "Ends").put("value", "<t:" + epochSeconds + ":f>").put(INLINE_FIELD, true);
            } catch (DateTimeParseException invalid) {
                return; // A malformed legacy expiration does not belong in the card.
            }
        }

        private static void addEventTimestamp(ObjectNode embed, String raw) {
            try {
                embed.put("timestamp", Instant.parse(raw).toString());
            } catch (DateTimeParseException invalid) {
                return; // A malformed display timestamp is optional.
            }
        }

        private void appendConfiguredStaffRoleMention(
                ObjectNode body, ObjectNode mentions, DiscordWebhookRoute route, boolean allowed
        ) {
            if (allowed && ALERTS_DESTINATION.equals(route.destination()) && !alertRoleId.isEmpty()) {
                body.put("content", "<@&" + alertRoleId + ">");
                mentions.putArray("roles").add(alertRoleId);
            }
        }

        private static String reportTitle(String eventType) {
            return switch (eventType) {
                case "REPORT_CREATED" -> "New Player Report";
                case "REPORT_OPEN" -> "Player Report Open";
                case "REPORT_CLAIMED" -> "Player Report Claimed";
                case "REPORT_AWAITING_REVIEW" -> "Player Report Awaiting Review";
                case "REPORT_CLOSED" -> "Player Report Closed";
                case "REPORT_NO_VIOLATION" -> "Player Report — No Violation";
                default -> prettyTitle(eventType);
            };
        }

        private static int reportColor(String eventType) {
            return switch (eventType) {
                case "REPORT_CLAIMED" -> 0x4688D5;
                case "REPORT_AWAITING_REVIEW" -> 0x8968C6;
                case "REPORT_CLOSED" -> 0x3F9C75;
                case "REPORT_NO_VIOLATION" -> 0x7B8796;
                default -> 0xD69C42;
            };
        }

        private static int punishmentColor(String eventType) {
            return switch (eventType) {
                case "PUNISHMENT_CREATED" -> 0xD64545;
                case "SANCTION_CHANGED" -> 0x27AE60;
                case "PUNISHMENT_APPROVAL_REQUIRED" -> 0x8968C6;
                case "PLAYER_FROZEN", "PLAYER_FREEZE_EXTENDED" -> 0x4688D5;
                case "PLAYER_UNFROZEN" -> 0x3F9C75;
                default -> 0x7B8796;
            };
        }

        private static String prettyTitle(String raw) {
            String safe = raw.replaceAll("([a-z])([A-Z])", "$1 $2")
                    .replace('_', ' ').replace('-', ' ')
                    .replaceAll("[^a-zA-Z0-9 :./]", "");
            String title = safe.isBlank() ? "Staff notification"
                    : Character.toUpperCase(safe.charAt(0)) + safe.substring(1);
            title = title.replace(" Id", " ID");
            if (title.length() > 130) {
                return title.substring(0, 129) + "…";
            }
            return title;
        }

        private static boolean isCompact(String field) {
            return switch (field) {
                case "staffId", "actorId", "rank", "server", "serverId", "state",
                        "staffMode", "vanished", "active", "sanctionType", "status" -> true;
                default -> false;
            };
        }

        private static int color(String destination) {
            return switch (destination) {
                case "punishments" -> 0xCD4A4A;
                case "logs-staffmode" -> 0x5382B4;
                case ALERTS_DESTINATION -> 0xC87A39;
                default -> 0x697586;
            };
        }

        static Delivery classify(int statusCode) {
            if (statusCode >= HTTP_SUCCESS_MINIMUM && statusCode < HTTP_REDIRECT_MINIMUM) {
                return Delivery.delivered();
            }
            if (statusCode >= HTTP_REDIRECT_MINIMUM && statusCode < HTTP_CLIENT_ERROR_MINIMUM) {
                return Delivery.failed("HTTP_REDIRECT_REJECTED");
            }
            if (statusCode == HTTP_TOO_MANY_REQUESTS) {
                return Delivery.failed("HTTP_429");
            }
            if (statusCode >= HTTP_SERVER_ERROR_MINIMUM) {
                return Delivery.failed("HTTP_5XX");
            }
            if (statusCode >= HTTP_CLIENT_ERROR_MINIMUM) {
                return Delivery.failed("HTTP_4XX");
            }
            return Delivery.failed("HTTP_INVALID_STATUS");
        }

        @Override
        public void close() {
            closeAction.run();
        }

        private static HttpClient createClient(Duration requestTimeout) {
            if (requestTimeout == null || requestTimeout.isZero() || requestTimeout.isNegative()) {
                throw new IllegalArgumentException("Discord request timeout must be positive");
            }
            return HttpClient.newBuilder()
                    .connectTimeout(requestTimeout)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
        }

        private static HttpExchange exchangeFor(HttpClient http) {
            return (endpoint, timeout, body) -> {
                HttpRequest request = HttpRequest.newBuilder(endpoint)
                        .timeout(timeout)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
                return response.statusCode();
            };
        }
    }
}
