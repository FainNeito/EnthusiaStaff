package net.enthusia.staff.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.Headers;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.enthusia.staff.common.CaseId;
import net.enthusia.staff.domain.OperationalMode;
import net.enthusia.staff.domain.application.SanctionChangeService;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.moderation.DiscordUserId;
import net.enthusia.staff.domain.website.LinkedAppealScope;
import net.enthusia.staff.domain.website.WebsiteAppealCandidate;
import net.enthusia.staff.domain.website.WebsiteAppealSubmission;
import net.enthusia.staff.domain.website.WebsiteAppealView;
import net.enthusia.staff.domain.website.WebsiteLinkedPunishment;
import net.enthusia.staff.domain.website.WebsiteLinkedPunishmentPage;
import org.junit.jupiter.api.Test;

final class WebsiteLinkedAppealRouterTest {
    private static final String LIST = "/v1/website/appeals/linked";
    private static final String SUBMIT = LIST + "/submit";
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final String DISCORD = "111111111111111111";
    private static final String ACCOUNT = "691fdc67-5bc9-5b55-a8da-0267edf42ec3";
    private static final UUID PLAYER = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PUNISHMENT = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID APPEAL = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final CaseId CASE = new CaseId("0123456789ABCDEF");
    private static final String REASON = "Please review the punishment.";
    private static final String KEY = "linked-appeal-test";
    private static final String NAME = "A".repeat(32);

    @Test
    void routesListingAndSerializesNullableTimestampsAndCursor() {
        RecordingStore store = new RecordingStore();
        Map<?, ?> page = response(router(store), LIST, """
                {"discordUserId":"%s","scope":"EXPIRED","minecraftUuid":"%s","cursor":"next_page"}
                """.formatted(DISCORD, PLAYER));
        assertEquals(1, store.calls);
        List<?> rows = assertInstanceOf(List.class, page.get("punishments"));
        Map<?, ?> row = assertInstanceOf(Map.class, rows.getFirst());
        assertEquals(PUNISHMENT.toString(), row.get("id"));
        assertEquals(PLAYER.toString(), row.get("minecraftUuid"));
        assertEquals(CASE.value(), row.get("caseId"));
        assertEquals("BAN", row.get("type"));
        assertEquals("Public reason", row.get("reason"));
        assertEquals(NOW.minusSeconds(100).toString(), row.get("createdAt"));
        assertEquals(NOW.minusSeconds(1).toString(), row.get("expiresAt"));
        assertEquals(NOW.plusSeconds(60).toString(), row.get("nextAppealAt"));
        assertEquals(false, row.get("active"));
        assertEquals(false, row.get("appealable"));
        assertTrue(page.containsKey("nextCursor"));
        assertNull(page.get("nextCursor"));
        assertFalse(row.containsKey("username"));
    }

    @Test
    void linkedSubmissionUsesOnlyServerResolvedNameAndExistingResponseShape() {
        RecordingStore store = new RecordingStore();
        Map<?, ?> body = response(router(store), SUBMIT, submission());
        assertEquals(1, store.calls);
        assertEquals(APPEAL.toString(), body.get("id"));
        assertEquals(PUNISHMENT.toString(), body.get("punishmentId"));
        assertEquals("OPEN", body.get("status"));
        assertEquals(1L, body.get("version"));
        assertEquals(NAME, body.get("player"));
        assertEquals(true, body.get("replayed"));
    }

    @Test
    void rejectsUnknownFieldsInvalidScopeAndUnexpectedQueryBeforeStoreCall() {
        RecordingStore store = new RecordingStore();
        WebsiteApiRouter router = router(store);
        String invalid = submission().replace("\"reason\":", "\"username\":\"Spoofed\",\"reason\":");
        assertEquals("UNKNOWN_FIELD", assertThrows(WebsiteApiException.class,
                () -> response(router, SUBMIT, invalid)).code());
        assertEquals("INVALID_APPEAL_SCOPE", assertThrows(WebsiteApiException.class,
                () -> response(router, LIST, """
                        {"discordUserId":"%s","scope":"PENDING"}
                        """.formatted(DISCORD))).code());
        assertEquals("UNKNOWN_QUERY_PARAMETER", assertThrows(WebsiteApiException.class,
                () -> response(router, LIST + "?limit=5", "{}")).code());
        assertEquals(0, store.calls);
    }

    private static String submission() {
        return """
                {"punishmentId":"%s","accountId":"%s","discordUserId":"%s","minecraftUuid":"%s",
                 "reason":"%s","idempotencyKey":"%s"}
                """.formatted(PUNISHMENT, ACCOUNT, DISCORD, PLAYER, REASON, KEY);
    }

    private static WebsiteApiRouter router(RecordingStore store) {
        AuthorizationPolicy authorization = (actor, action) -> true;
        return new WebsiteApiRouter(store, authorization,
                new SanctionChangeService(authorization,
                        request -> new net.enthusia.staff.domain.sanction.SanctionChangeResult.Applied(1, false)),
                () -> OperationalMode.ACTIVE, Clock.fixed(NOW, ZoneOffset.UTC),
                new WebsiteReviewerAuthority(ignored -> Optional.of(StaffRank.FOUNDER)));
    }

    private static Map<?, ?> response(WebsiteApiRouter router, String path, String body) {
        Headers headers = new Headers();
        headers.set("content-type", "application/json; charset=utf-8");
        return assertInstanceOf(Map.class, router.route("POST", URI.create(path), headers,
                body.getBytes(StandardCharsets.UTF_8)));
    }

    private static final class RecordingStore extends WebsiteModerationStoreStub {
        private int calls;

        @Override
        public WebsiteLinkedPunishmentPage linkedPunishments(
                DiscordUserId discordUserId, LinkedAppealScope scope, Optional<UUID> minecraftUuid,
                Optional<String> cursor, int limit, Instant now
        ) {
            calls++;
            assertEquals(DISCORD, discordUserId.value());
            assertEquals(LinkedAppealScope.EXPIRED, scope);
            assertEquals(Optional.of(PLAYER), minecraftUuid);
            assertEquals(Optional.of("next_page"), cursor);
            assertEquals(100, limit);
            assertEquals(NOW, now);
            return new WebsiteLinkedPunishmentPage(List.of(new WebsiteLinkedPunishment(
                    new WebsiteAppealCandidate(PUNISHMENT, CASE, "BAN", "Public reason", NOW.minusSeconds(100)),
                    PLAYER, false, Optional.of(NOW.minusSeconds(1)), Optional.of(NOW.plusSeconds(60))
            )), Optional.empty());
        }

        @Override
        public WebsiteAppealSubmission submitLinkedAppeal(
                UUID punishmentId, String accountId, DiscordUserId discordUserId, UUID minecraftUuid,
                String reason, String idempotencyKey, Instant now
        ) {
            calls++;
            assertEquals(PUNISHMENT, punishmentId);
            assertEquals(ACCOUNT, accountId);
            assertEquals(DISCORD, discordUserId.value());
            assertEquals(PLAYER, minecraftUuid);
            assertEquals(REASON, reason);
            assertEquals(KEY, idempotencyKey);
            assertEquals(NOW, now);
            return new WebsiteAppealSubmission(new WebsiteAppealView(APPEAL, PUNISHMENT, CASE,
                    "BAN", NAME, reason, "OPEN", 1, null, null, NOW, NOW), true);
        }
    }
}
