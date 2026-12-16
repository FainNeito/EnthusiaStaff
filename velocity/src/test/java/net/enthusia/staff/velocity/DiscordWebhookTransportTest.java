package net.enthusia.staff.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class DiscordWebhookTransportTest {
    private static final String NAME_KEY = "name";
    private static final String THUMBNAIL_KEY = "thumbnail";
    private static final String FIELDS_KEY = "fields";
    private static final String VALUE_KEY = "value";

    private static final String STAGING_HOST = "discord-staging.example.test";

    @Test
    void isolatedExchangeReceivesApprovedHttpsRouteAndMentionSafeBody() throws Exception {
        AtomicReference<URI> endpoint = new AtomicReference<>();
        AtomicReference<Duration> timeout = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        DiscordWebhookTransport.Jdk transport = new DiscordWebhookTransport.Jdk(
                Duration.ofSeconds(2),
                (uri, requestTimeout, jsonBody) -> {
                    endpoint.set(uri);
                    timeout.set(requestTimeout);
                    body.set(jsonBody);
                    return 204;
                }
        );
        DiscordWebhookRoute route = stagingRoute();

        DiscordWebhookTransport.Delivery delivery = transport.send(
                route,
                "REPORT_CREATED\nreportId=r-1"
        );

        assertTrue(delivery.success());
        assertEquals(route.endpoint(), endpoint.get());
        assertEquals(Duration.ofSeconds(2), timeout.get());
        JsonNode payload = new ObjectMapper().readTree(body.get());
        assertTrue(payload.path("content").isMissingNode());
        assertEquals("New Player Report", payload.path("embeds").get(0).path("title").asText());
        assertTrue(payload.path("embeds").get(0).path("footer").path("text").asText().contains("Report r-1"));
        assertTrue(payload.path("allowed_mentions").path("parse").isArray());
        assertEquals(0, payload.path("allowed_mentions").path("parse").size());
    }

    @Test
    void privateReportEmbedsUseNamesReadableReasonStatusColorsAndNoMentions() throws Exception {
        AtomicReference<String> sent = new AtomicReference<>();
        DiscordWebhookTransport.Jdk transport = new DiscordWebhookTransport.Jdk(
                Duration.ofSeconds(2), (uri, timeout, body) -> { sent.set(body); return 204; });
        DiscordWebhookRoute route = stagingRoute();
        assertTrue(transport.send(route,
                "REPORT_CREATED\nreportId=report-1\ntargetName=Steve\nreporterName=Alex"
                        + "\nreason=Combat Cheating\nserverId=SMP"
                        + "\navatarId=8667ba71b85a4004af54457a9734eed7\nwhen=2026-08-10T00:00:00Z").success());
        JsonNode payload = new ObjectMapper().readTree(sent.get());
        JsonNode embed = payload.path("embeds").get(0);
        assertEquals("New Player Report", embed.path("title").asText());
        assertEquals(0xD69C42, embed.path("color").asInt());
        assertEquals("Steve", embed.path("author").path(NAME_KEY).asText());
        assertEquals("Combat Cheating", embed.path("description").asText());
        assertEquals("https://mc-heads.net/avatar/8667ba71b85a4004af54457a9734eed7/64",
                embed.path(THUMBNAIL_KEY).path("url").asText());
        assertEquals("2026-08-10T00:00:00Z", embed.path("timestamp").asText());
        assertTrue(embed.path("footer").path("text").asText().contains("Investigation lead"));
        assertTrue(embed.path("footer").path("text").asText().contains("Report report-1"));
        assertEquals(2, embed.path(FIELDS_KEY).size());
        assertEquals("Reported by", embed.path(FIELDS_KEY).get(0).path(NAME_KEY).asText());
        assertEquals("Alex", embed.path(FIELDS_KEY).get(0).path(VALUE_KEY).asText());
        assertTrue(embed.path(FIELDS_KEY).get(0).path("inline").asBoolean());
        assertEquals("Server", embed.path(FIELDS_KEY).get(1).path(NAME_KEY).asText());
        assertTrue(payload.path("content").isMissingNode());
        assertEquals(0, payload.path("allowed_mentions").path("parse").size());
        assertEquals(1, payload.path("embeds").size());

        assertTrue(transport.send(route, "REPORT_CLAIMED\nstate=CLAIMED\nactor=Moderator"
                + "\navatarId=https://untrusted.example/player.png\nwhen=invalid").success());
        embed = new ObjectMapper().readTree(sent.get()).path("embeds").get(0);
        assertEquals("Player Report Claimed", embed.path("title").asText());
        assertEquals(0x4688D5, embed.path("color").asInt());
        assertEquals(1, embed.path(FIELDS_KEY).size());
        assertEquals("Claimed by", embed.path(FIELDS_KEY).get(0).path(NAME_KEY).asText());
        assertEquals("Moderator", embed.path(FIELDS_KEY).get(0).path(VALUE_KEY).asText());
        assertTrue(embed.path(THUMBNAIL_KEY).isMissingNode());
        assertTrue(embed.path("timestamp").isMissingNode());
        assertTrue(transport.send(route, "REPORT_CLOSED\nstate=CLOSED").success());
        embed = new ObjectMapper().readTree(sent.get()).path("embeds").get(0);
        assertEquals(0x3F9C75, embed.path("color").asInt());
        assertTrue(transport.send(route, "REPORT_NO_VIOLATION\nstate=NO_VIOLATION").success());
        embed = new ObjectMapper().readTree(sent.get()).path("embeds").get(0);
        assertEquals(0x7B8796, embed.path("color").asInt());
    }

    @Test
    void punishmentEmbedsUseACompactPlayerCardWithoutInternalFields() throws Exception {
        AtomicReference<String> sent = new AtomicReference<>();
        DiscordWebhookTransport.Jdk transport = new DiscordWebhookTransport.Jdk(
                Duration.ofSeconds(2), (uri, timeout, body) -> { sent.set(body); return 204; });
        DiscordWebhookRoute route = DiscordWebhookRoute.approvedStaging(
                "punishments", URI.create("https://" + STAGING_HOST + "/punishments"), Set.of(STAGING_HOST)
        );

        assertTrue(transport.send(route, "PUNISHMENT_CREATED\nplayer=Alex\nreason=Damaging builds"
                + "\noutcome=Network ban (7 days)\nactor=Moderator (Admin)\ntargetId=hidden-id"
                + "\navatarId=8667ba71b85a4004af54457a9734eed7\nwhen=2026-08-10T00:00:00Z").success());

        JsonNode embed = new ObjectMapper().readTree(sent.get()).path("embeds").get(0);
        assertEquals("Punishment issued", embed.path("title").asText());
        assertEquals("Alex", embed.path("author").path(NAME_KEY).asText());
        assertEquals("Damaging builds", embed.path("description").asText());
        assertEquals(2, embed.path(FIELDS_KEY).size());
        assertEquals("Issued by", embed.path(FIELDS_KEY).get(1).path(NAME_KEY).asText());
        assertEquals("Moderator (Admin)", embed.path(FIELDS_KEY).get(1).path(VALUE_KEY).asText());
        assertEquals("Network ban (7 days)", embed.path(FIELDS_KEY).get(0).path(VALUE_KEY).asText());
        assertEquals("https://mc-heads.net/avatar/8667ba71b85a4004af54457a9734eed7/64",
                embed.path(THUMBNAIL_KEY).path("url").asText());
        assertEquals("2026-08-10T00:00:00Z", embed.path("timestamp").asText());
        assertFalse(sent.get().contains("hidden-id"));

        assertTrue(transport.send(route, "PUNISHMENT_REQUEST_SUBMITTED\nplayer=Alex"
                + "\nreason=Damaging builds\nactor=ExampleHelper (Helper)").success());
        JsonNode requested = new ObjectMapper().readTree(sent.get()).path("embeds").get(0);
        assertEquals("Submitted by", requested.path(FIELDS_KEY).get(0).path(NAME_KEY).asText());
        assertEquals("ExampleHelper (Helper)", requested.path(FIELDS_KEY).get(0).path(VALUE_KEY).asText());

        assertTrue(transport.send(route, "SANCTION_CHANGED\nplayer=Alex\noutcome=Reduce Duration"
                + "\nends=2026-08-11T00:00:00Z\navatarId=https://untrusted.example/player.png").success());
        JsonNode updated = new ObjectMapper().readTree(sent.get()).path("embeds").get(0);
        assertEquals("Punishment updated", updated.path("title").asText());
        assertEquals("Ends", updated.path(FIELDS_KEY).get(1).path(NAME_KEY).asText());
        assertTrue(updated.path(FIELDS_KEY).get(1).path(VALUE_KEY).asText().startsWith("<t:"));
        assertTrue(updated.path(THUMBNAIL_KEY).isMissingNode());
    }

    @Test
    void staffActionUsesEmbedsWithMentionsDisabled() throws Exception {
        AtomicReference<String> sent = new AtomicReference<>();
        DiscordWebhookTransport.Jdk transport = new DiscordWebhookTransport.Jdk(
                Duration.ofSeconds(2), (uri, timeout, body) -> { sent.set(body); return 204; }
        );
        DiscordWebhookRoute staffRoute = DiscordWebhookRoute.approvedStaging(
                "logs-staffmode", URI.create("https://" + STAGING_HOST + "/staff"), Set.of(STAGING_HOST)
        );
        assertTrue(transport.send(staffRoute,
                "STAFF_ACTION\nname=Moderator\naction=command\ndetail=/msg (arguments withheld)").success());
        JsonNode payload = new ObjectMapper().readTree(sent.get());
        JsonNode embed = payload.path("embeds").get(0);
        assertEquals("STAFF ACTION", embed.path("title").asText());
        assertEquals(0x5382B4, embed.path("color").asInt());
        assertEquals(3, embed.path(FIELDS_KEY).size());
        assertTrue(payload.path("content").isMissingNode());
        assertEquals(0, payload.path("allowed_mentions").path("parse").size());
    }

    @Test
    void alertsCanPingOnlyAnExplicitlyConfiguredRole() throws Exception {
        AtomicReference<String> sent = new AtomicReference<>();
        String role = "123456789012345678";
        DiscordWebhookTransport.Jdk transport = new DiscordWebhookTransport.Jdk(
                Duration.ofSeconds(2), (uri, timeout, body) -> { sent.set(body); return 204; }, role
        );
        DiscordWebhookRoute alert = DiscordWebhookRoute.approvedStaging(
                "alerts", URI.create("https://" + STAGING_HOST + "/alerts"), Set.of(STAGING_HOST)
        );
        DiscordWebhookRoute punishment = DiscordWebhookRoute.approvedStaging(
                "punishments", URI.create("https://" + STAGING_HOST + "/punishments"), Set.of(STAGING_HOST)
        );
        transport.send(alert, "ALT_EVASION_REVIEW\\ntargetId=player");
        JsonNode alertPayload = new ObjectMapper().readTree(sent.get());
        assertEquals("<@&" + role + ">", alertPayload.path("content").asText());
        assertEquals(role, alertPayload.path("allowed_mentions").path("roles").get(0).asText());
        assertEquals(0, alertPayload.path("allowed_mentions").path("parse").size());
        transport.send(alert, "ALT_EVASION_REVIEW\\ntargetId=player", false);
        JsonNode quietRetry = new ObjectMapper().readTree(sent.get());
        assertTrue(quietRetry.path("content").isMissingNode());
        assertTrue(quietRetry.path("allowed_mentions").path("roles").isMissingNode());
        transport.send(punishment, "PUNISHMENT_CREATED\\ntargetId=player");
        JsonNode punishmentPayload = new ObjectMapper().readTree(sent.get());
        assertTrue(punishmentPayload.path("content").isMissingNode());
        assertTrue(punishmentPayload.path("allowed_mentions").path("roles").isMissingNode());
    }

    @Test
    void injectedExchangeRemainsExternallyOwnedWhenTransportCloses() {
        CloseTrackingExchange exchange = new CloseTrackingExchange();
        DiscordWebhookTransport.Jdk transport = new DiscordWebhookTransport.Jdk(Duration.ofSeconds(2), exchange);

        transport.close();
        DiscordWebhookTransport.Delivery delivery = transport.send(stagingRoute(), "REPORT_CREATED\nreportId=r-1");

        assertFalse(exchange.closed);
        assertEquals(1, exchange.calls);
        assertTrue(delivery.success());
    }

    @Test
    void successfulResponsesAreAccepted() {
        assertTrue(DiscordWebhookTransport.Jdk.classify(200).success());
        assertTrue(DiscordWebhookTransport.Jdk.classify(204).success());
        assertEquals("NONE", DiscordWebhookTransport.Jdk.classify(204).errorCode());
    }

    @Test
    void redirectsAreRejectedInsteadOfFollowed() {
        DiscordWebhookTransport.Delivery delivery = DiscordWebhookTransport.Jdk.classify(302);
        assertFalse(delivery.success());
        assertEquals("HTTP_REDIRECT_REJECTED", delivery.errorCode());
    }

    @Test
    void retryRelevantResponseClassesStayDistinct() {
        assertEquals("HTTP_429", DiscordWebhookTransport.Jdk.classify(429).errorCode());
        assertEquals("HTTP_5XX", DiscordWebhookTransport.Jdk.classify(503).errorCode());
        assertEquals("HTTP_4XX", DiscordWebhookTransport.Jdk.classify(404).errorCode());
        assertEquals("HTTP_INVALID_STATUS", DiscordWebhookTransport.Jdk.classify(101).errorCode());
    }

    private static DiscordWebhookRoute stagingRoute() {
        return DiscordWebhookRoute.approvedStaging(
                "reports",
                URI.create("https://" + STAGING_HOST + "/webhook/reports"),
                Set.of(STAGING_HOST)
        );
    }

    private static final class CloseTrackingExchange implements DiscordWebhookTransport.Jdk.HttpExchange, AutoCloseable {
        private int calls;
        private boolean closed;

        @Override
        public int post(URI endpoint, Duration timeout, String body) throws IOException, InterruptedException {
            calls++;
            return 204;
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
