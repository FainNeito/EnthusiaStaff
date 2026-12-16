package net.enthusia.staff.velocity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.enthusia.staff.domain.discord.DiscordOutboxMessage;
import net.enthusia.staff.domain.player.PlayerIdentity;
import net.enthusia.staff.domain.player.PlayerNames;
import net.enthusia.staff.domain.player.PlayerPlatform;
import net.enthusia.staff.domain.report.ReportReasonLabel;

final class DiscordEventRenderer {
    private static final int MAX_PAYLOAD_CHARACTERS = 16_384;
    private static final int MAX_FIELD_CHARACTERS = 180;
    private static final int MAX_ARRAY_VALUES = 8;
    private static final int MAX_CONTENT_CHARACTERS = 1_800;
    private static final char BACKTICK = '`';
    private static final char REPLACEMENT_CHARACTER = '\uFFFD';
    private static final String ACTOR = "actor";
    private static final String PUNISHMENTS = "punishments";
    private static final String REPORTS = "reports";
    private static final String REASON_ID = "reasonId";
    private static final java.util.Set<String> STORED_PLAYER_LABELS = java.util.Set.of(
            ACTOR, "name", "targetName", "reporterName");
    private static final int UUID_TEXT_LENGTH = 36;
    private static final String REQUEST_SUBMITTED = "PUNISHMENT_REQUEST_SUBMITTED";
    private static final String TARGET_ID = "targetId";
    private static final String STATE = "state";
    private static final Map<String, String> PLAYER_FIELDS = Map.of(
            TARGET_ID, "targetName",
            "actorId", "actorName",
            "staffId", "staffName",
            "relatedPlayerId", "relatedPlayerName",
            "sourcePlayerId", "sourcePlayerName",
            "requesterId", "requesterName"
    );
    private static final Map<String, List<String>> ALLOWED_FIELDS = Map.of(
            PUNISHMENTS, List.of(),
            REPORTS, List.of(),
            "logs-staffmode", List.of(
                    "eventId", "staffId", TARGET_ID, "actorId", ACTOR, "name", "sessionId",
                    "rank", "active", "vanished", "staffMode", "server", "serverId",
                    "action", "detail", "reason", "ts", STATE
            ),
            "alerts", List.of(
                    "caseId", TARGET_ID, "relatedPlayerId", "sourcePlayerId",
                    "sanctionId", "sourceSanctionId", "sanctionType",
                    "relationshipState", "confidencePolicyGrade", "trigger",
                    "requestId", "requestRevision", "requesterId", "requiredRank", REASON_ID,
                    "visibility", "reportId", "destination",
                    "errorCode", "status", STATE, "type", "serverId"
            )
    );

    private final ObjectMapper json;
    private final Function<String, Optional<PlayerIdentity>> players;

    DiscordEventRenderer() {
        this(ignored -> Optional.empty());
    }

    DiscordEventRenderer(Function<String, Optional<PlayerIdentity>> players) {
        this.json = new ObjectMapper();
        this.players = java.util.Objects.requireNonNull(players, "players");
    }

    String render(DiscordOutboxMessage message) {
        if (message == null) {
            throw new IllegalArgumentException("Discord outbox message is required");
        }
        List<String> allowed = ALLOWED_FIELDS.get(message.destination());
        if (allowed == null) {
            throw new IllegalArgumentException("Discord destination has no rendering policy");
        }
        if (message.payloadJson().length() > MAX_PAYLOAD_CHARACTERS) {
            throw new IllegalArgumentException("Discord event payload exceeds the rendering limit");
        }
        JsonNode payload = parseObject(message.payloadJson());
        StringBuilder rendered = new StringBuilder();
        rendered.append(message.eventType());
        if (PUNISHMENTS.equals(message.destination())) {
            appendPunishment(rendered, payload, message);
            return truncateWithEllipsis(rendered.toString(), MAX_CONTENT_CHARACTERS);
        }
        if (REPORTS.equals(message.destination())) {
            appendReport(rendered, payload, message.createdAt());
            return truncateWithEllipsis(rendered.toString(), MAX_CONTENT_CHARACTERS);
        }
        for (String field : allowed) {
            JsonNode value = payload.get(field);
            String safe = safeValue(value);
            if (safe != null) {
                appendEventField(rendered, field, safe);
            }
        }
        if ("PUNISHMENT_APPROVAL_REQUIRED".equals(message.eventType())) {
            String requestId = safeValue(payload.get("requestId"));
            if (requestId != null && requestId.matches("[0-9a-fA-F-]{36}")) {
                appendField(rendered, "review", "/review-request request-id:" + requestId
                        + " decision:approve (or deny with a note)");
            }
        }
        return truncateWithEllipsis(rendered.toString(), MAX_CONTENT_CHARACTERS);
    }

    private void appendEventField(StringBuilder rendered, String field, String value) {
        String playerLabel = PLAYER_FIELDS.get(field);
        if (playerLabel != null) {
            appendField(rendered, playerLabel, currentPlayerName(value));
        } else if (STORED_PLAYER_LABELS.contains(field)) {
            appendField(rendered, field, PlayerNames.display(value));
        } else {
            appendField(rendered, field, value);
        }
    }

    private void appendReport(StringBuilder rendered, JsonNode payload, Instant createdAt) {
        Optional<PlayerIdentity> target = findPlayer(firstText(payload, TARGET_ID));
        appendField(rendered, "targetName", reportPlayerName(firstText(payload, "targetName"), target));
        String reporter = firstText(payload, "reporterName");
        String reporterId = firstText(payload, "reporterId");
        if (!reporter.isEmpty() || !reporterId.isEmpty()) {
            String name = PlayerNames.display(reporter);
            appendField(rendered, "reporterName",
                    PlayerNames.UNKNOWN_PLAYER.equals(name) ? currentPlayerName(reporterId) : name);
        }
        String reasonId = firstText(payload, "reasonId");
        if (!reasonId.isEmpty()) {
            appendField(rendered, "reason", "reputation.false".equalsIgnoreCase(reasonId)
                    ? "False or unjustified reputation" : ReportReasonLabel.display(reasonId));
        }
        appendField(rendered, "serverId", firstText(payload, "serverId"));
        appendField(rendered, "actor", staffLabel(payload, "actor"));
        appendField(rendered, "reportId", firstText(payload, "reportId"));
        appendPlayerAvatar(rendered, target);
        appendField(rendered, "when", createdAt.toString());
    }

    private static String reportPlayerName(String recorded, Optional<PlayerIdentity> identity) {
        String name = PlayerNames.display(recorded);
        return PlayerNames.UNKNOWN_PLAYER.equals(name)
                ? identity.map(PlayerNames::label).map(DiscordEventRenderer::sanitize).orElse(name) : name;
    }

    private String currentPlayerName(String rawId) {
        return findPlayer(rawId).map(PlayerNames::label).map(DiscordEventRenderer::sanitize)
                .orElse(PlayerNames.UNKNOWN_PLAYER);
    }

    private void appendPunishment(StringBuilder rendered, JsonNode payload, DiscordOutboxMessage message) {
        Optional<PlayerIdentity> target = findPlayer(firstText(payload, TARGET_ID, "subjectId"));
        appendField(rendered, "player", target.map(PlayerNames::label).map(DiscordEventRenderer::sanitize)
                .orElse(PlayerNames.UNKNOWN_PLAYER));
        String reason = firstText(payload, "publicReason", "reason");
        if (reason.isEmpty()) {
            String reasonId = firstText(payload, REASON_ID);
            if (!reasonId.isEmpty()) {
                reason = ReportReasonLabel.display(reasonId.substring(reasonId.indexOf('.') + 1));
            }
        }
        appendField(rendered, "reason", reason);
        appendField(rendered, "outcome", truncateWithEllipsis(punishmentOutcome(payload), MAX_FIELD_CHARACTERS));
        String staff = REQUEST_SUBMITTED.equals(message.eventType())
                ? staffLabel(payload, "requester") : staffLabel(payload, ACTOR);
        appendField(rendered, ACTOR, truncateWithEllipsis(staff, MAX_FIELD_CHARACTERS));
        appendField(rendered, "ends", firstText(payload, "resultingExpiration"));
        appendPlayerAvatar(rendered, target);
        appendField(rendered, "when", message.createdAt().toString());
    }

    private static void appendPlayerAvatar(StringBuilder rendered, Optional<PlayerIdentity> target) {
        target.filter(identity -> identity.platform() == PlayerPlatform.JAVA)
                .filter(identity -> identity.playerId().version() == 4 && identity.playerId().variant() == 2)
                .ifPresent(identity -> appendField(
                        rendered, "avatarId", identity.playerId().toString().replace("-", "")
                ));
    }

    private Optional<PlayerIdentity> findPlayer(String rawId) {
        if (rawId.length() != UUID_TEXT_LENGTH) {
            return Optional.empty();
        }
        try {
            UUID id = UUID.fromString(rawId);
            if (!id.toString().equalsIgnoreCase(rawId)) {
                return Optional.empty();
            }
            return players.apply(id.toString()).filter(identity -> identity.playerId().equals(id));
        } catch (RuntimeException unavailable) {
            // An unavailable directory must not block delivery of the original event.
            return Optional.empty();
        }
    }

    private String staffLabel(JsonNode payload, String role) {
        String recordedName = firstText(payload, role + "Name");
        String staffId = firstText(payload, role + "Id");
        String rank = firstText(payload, role + "Rank");
        if (recordedName.isEmpty() && staffId.isEmpty() && rank.isEmpty()) {
            return "";
        }
        String name = PlayerNames.display(recordedName);
        if (PlayerNames.UNKNOWN_PLAYER.equals(name) && !staffId.isEmpty()) {
            name = currentPlayerName(staffId);
        }
        return rank.isEmpty() ? name : name + " (" + ReportReasonLabel.display(rank) + ")";
    }

    private static String punishmentOutcome(JsonNode payload) {
        String details = firstText(payload, "sanctionDetails", "sanctionTypes", "sanctionType");
        if (!details.isEmpty()) {
            String words = details.toLowerCase(Locale.ROOT).replace('_', ' ');
            return Character.toUpperCase(words.charAt(0)) + words.substring(1);
        }
        String status = firstText(payload, "action", "resultingStatus", "status", STATE, "decision", "outcome");
        return status.isEmpty() ? "" : ReportReasonLabel.display(status);
    }

    private static String firstText(JsonNode payload, String... fields) {
        for (String field : fields) {
            String value = safeValue(payload.get(field));
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private JsonNode parseObject(String raw) {
        final JsonNode payload;
        try {
            payload = json.readTree(raw);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Discord event payload is not valid JSON", exception);
        }
        if (payload == null || !payload.isObject()) {
            throw new IllegalArgumentException("Discord event payload must be a JSON object");
        }
        return payload;
    }

    private static String safeValue(JsonNode value) {
        if (value == null || value.isNull() || (value.isContainerNode() && !value.isArray())) {
            return null;
        }
        if (value.isArray()) {
            return safeArray(value);
        }
        if (!value.isValueNode()) {
            return null;
        }
        return sanitize(value.isTextual() ? value.textValue() : value.asText());
    }

    private static String safeArray(JsonNode values) {
        StringBuilder safe = new StringBuilder();
        int count = 0;
        for (JsonNode value : values) {
            if (count >= MAX_ARRAY_VALUES || unsupportedArrayValue(value)) {
                break;
            }
            String item = sanitize(value.isTextual() ? value.textValue() : value.asText());
            if (item.isEmpty()) {
                continue;
            }
            if (!safe.isEmpty()) {
                safe.append(", ");
            }
            safe.append(item);
            count++;
        }
        return safe.isEmpty() ? null : safe.toString();
    }

    private static boolean unsupportedArrayValue(JsonNode value) {
        return !value.isValueNode() || value.isNull();
    }

    private static String sanitize(String raw) {
        StringBuilder result = new StringBuilder(raw.length());
        for (int index = 0; index < raw.length();) {
            index += appendSanitizedCodeUnit(raw, index, result);
        }
        String normalized = result.toString().trim().replaceAll("\\s+", " ");
        return truncateWithEllipsis(normalized, MAX_FIELD_CHARACTERS);
    }

    private static int appendSanitizedCodeUnit(String raw, int index, StringBuilder result) {
        char character = raw.charAt(index);
        if (Character.isISOControl(character)) {
            result.append(' ');
            return 1;
        }
        if (character == BACKTICK) {
            result.append('\'');
            return 1;
        }
        if (Character.isHighSurrogate(character)) {
            return appendHighSurrogate(raw, index, result, character);
        }
        if (Character.isLowSurrogate(character)) {
            result.append(REPLACEMENT_CHARACTER);
            return 1;
        }
        result.append(character);
        return 1;
    }

    private static int appendHighSurrogate(String raw, int index, StringBuilder result, char highSurrogate) {
        int lowIndex = index + 1;
        if (lowIndex < raw.length() && Character.isLowSurrogate(raw.charAt(lowIndex))) {
            result.append(highSurrogate).append(raw.charAt(lowIndex));
            return 2;
        }
        result.append(REPLACEMENT_CHARACTER);
        return 1;
    }

    static String truncateWithEllipsis(String value, int maximumCharacters) {
        if (value.length() <= maximumCharacters) {
            return value;
        }
        int boundary = maximumCharacters - 1;
        if (boundary > 0 && Character.isHighSurrogate(value.charAt(boundary - 1))) {
            boundary--;
        }
        return value.substring(0, boundary) + "…";
    }

    private static void appendField(StringBuilder rendered, String field, String value) {
        if (value.isBlank()) {
            return;
        }
        rendered.append('\n').append(field).append('=').append(value);
    }
}
