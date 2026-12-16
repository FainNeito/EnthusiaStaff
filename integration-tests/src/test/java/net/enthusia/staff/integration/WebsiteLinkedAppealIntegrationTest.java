package net.enthusia.staff.integration;

import static net.enthusia.staff.integration.MariaDbIntegrationSupport.databaseConfig;
import static net.enthusia.staff.integration.MariaDbIntegrationSupport.insertCase;
import static net.enthusia.staff.integration.MariaDbIntegrationSupport.insertPlayer;
import static net.enthusia.staff.integration.MariaDbIntegrationSupport.insertSanction;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.crypto.spec.SecretKeySpec;
import net.enthusia.staff.common.CaseId;
import net.enthusia.staff.common.security.PunishmentCodeProtector;
import net.enthusia.staff.domain.moderation.DiscordMinecraftLinkSource;
import net.enthusia.staff.domain.moderation.DiscordUserId;
import net.enthusia.staff.domain.ports.DiscordModerationPersistenceStore;
import net.enthusia.staff.domain.ports.WebsiteModerationStore;
import net.enthusia.staff.domain.website.AppealAcceptancePreparation;
import net.enthusia.staff.domain.website.LinkedAppealScope;
import net.enthusia.staff.domain.website.WebsiteAppealSubmission;
import net.enthusia.staff.domain.website.WebsiteLinkedPunishmentPage;
import net.enthusia.staff.domain.website.WebsiteModerationException;
import net.enthusia.staff.persistence.JdbcWebsiteModerationStore;
import net.enthusia.staff.persistence.MariaDb;
import net.enthusia.staff.persistence.MariaDbRuntime;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SuppressWarnings({"PMD.NcssCount", "PMD.AvoidDuplicateLiterals"})
class WebsiteLinkedAppealIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");
    private static final Instant NEXT = NOW.plus(Duration.ofDays(14));
    private static final String REASON = "Please review the exact punishment and its context.";
    private static final String LONG_NAME = "A".repeat(32);
    private static final DiscordUserId OWNER = new DiscordUserId("111111111111111111");
    private static final String ACCOUNT = "691fdc67-5bc9-5b55-a8da-0267edf42ec3";
    private static final DiscordUserId OTHER = new DiscordUserId("111111111111111112");
    private static final String OTHER_ACCOUNT = "de6a032f-ce86-58cf-8d76-52a033eac08f";
    private static final DiscordUserId CONCURRENT_OWNER = new DiscordUserId("111111111111111113");
    private static final String CONCURRENT_ACCOUNT = "c56700de-3469-5c01-9547-b1e0b84e0bb1";
    private static final DiscordUserId MIGRATION_OWNER = new DiscordUserId("111111111111111114");
    private static final String MIGRATION_ACCOUNT = "60229e4e-e2fa-547b-8159-57b1cfc80e66";
    private static final DiscordUserId REPLAY_OWNER = new DiscordUserId("111111111111111115");
    private static final String REPLAY_ACCOUNT = "44694ab0-8e3d-5709-9744-5ba1450e3806";
    private static final PunishmentCodeProtector CODE_PROTECTOR = testProtector();

    @Container
    private static final MariaDBContainer<?> DATABASE = new MariaDBContainer<>("mariadb:11.8.3")
            .withDatabaseName("enthusia_staff_linked_appeal_test")
            .withUsername("linked_appeal_user")
            .withPassword(UUID.randomUUID().toString());

    private static Fixture migrated;
    private static UUID legacyAppealId;

    @BeforeAll
    static void migrateWithExistingAppeal() throws SQLException {
        try (var dataSource = MariaDb.open(databaseConfig(DATABASE))) {
            Flyway.configure(MariaDb.class.getClassLoader()).dataSource(dataSource)
                    .locations("classpath:db/migration").target("31").load().migrate();
            migrated = seed(1, "LegacyPlayer", "ACTIVE", NOW.plusSeconds(86_400 * 30L));
            WebsiteModerationStore store = new JdbcWebsiteModerationStore(dataSource, CODE_PROTECTOR,
                    new ObjectMapper());
            store.ensureEligibleCodes(NOW, 100);
            String code = store.codeForSanction(migrated.punishment(), NOW).orElseThrow().code();
            store.claimCode(code, MIGRATION_ACCOUNT, "LegacyPlayer", NOW);
            legacyAppealId = store.submitAppeal(migrated.punishment(), MIGRATION_ACCOUNT,
                    "LegacyPlayer", REASON, "legacy-before-v32", NOW).appeal().appealId();
            MariaDb.migrate(dataSource);
        }
    }

    @Test
    void migratesExistingAppealAndPermitsAnotherAfterCooldownWithoutBreakingExactAcceptance() {
        try (MariaDbRuntime runtime = MariaDb.initialize(databaseConfig(DATABASE))) {
            link(runtime.discordModerationPersistenceStore(), MIGRATION_OWNER, migrated.player());
            WebsiteModerationStore store = runtime.websiteModerationStore(CODE_PROTECTOR);
            WebsiteAppealSubmission old = submit(store, migrated, MIGRATION_OWNER, MIGRATION_ACCOUNT,
                    "legacy-before-v32", NOW.plusSeconds(1));
            assertTrue(old.replayed());
            assertEquals(legacyAppealId, old.appeal().appealId());
            WebsiteAppealSubmission newer = submit(store, migrated, MIGRATION_OWNER, MIGRATION_ACCOUNT,
                    "after-migration-v32", NEXT);
            assertNotEquals(legacyAppealId, newer.appeal().appealId());
            assertEquals(2, store.playerAppeals(MIGRATION_ACCOUNT, 100, NEXT).size());
            var reviewer = UUID.randomUUID();
            var claimed = store.claimAppeal(legacyAppealId, 1, reviewer, "MOD", "legacy-claim-v32", NEXT);
            var decision = store.prepareAppealDecision(legacyAppealId, claimed.appeal().version(), "approve",
                    "Evidence supports the appeal.", reviewer, "MOD", "legacy-decision-v32", NEXT);
            assertTrue(decision.requiresAcceptance());
            var prepared = store.prepareAppealAcceptance(legacyAppealId, migrated.punishment(), migrated.caseId(),
                    MIGRATION_ACCOUNT, "workflow:" + legacyAppealId, NEXT);
            assertTrue(prepared instanceof AppealAcceptancePreparation.Ready);
        }
    }

    @Test
    void listIsOwnedScopedAndPagedAndExpiredAppealCanBeSubmitted() throws SQLException {
        Fixture active = seed(10, LONG_NAME, "ACTIVE", NOW.plusSeconds(60));
        Fixture expired = seed(11, LONG_NAME, "EXPIRED", NOW.minusSeconds(1));
        Fixture other = seed(12, "OtherPlayer", "ACTIVE", null);
        Fixture elapsed = seed(13, "ElapsedPlayer", "ACTIVE", NOW);
        try (MariaDbRuntime runtime = MariaDb.initialize(databaseConfig(DATABASE))) {
            var links = runtime.discordModerationPersistenceStore();
            link(links, OWNER, active.player());
            link(links, OWNER, expired.player());
            link(links, OWNER, elapsed.player());
            link(links, OTHER, other.player());
            WebsiteModerationStore store = runtime.websiteModerationStore(CODE_PROTECTOR);
            assertEquals(List.of(active.punishment()), ids(list(store, OWNER, LinkedAppealScope.ACTIVE, null, null, 100)));
            assertEquals(2, list(store, OWNER, LinkedAppealScope.EXPIRED, null, null, 100).items().size());
            WebsiteLinkedPunishmentPage first = list(store, OWNER, LinkedAppealScope.ALL, null, null, 2);
            assertEquals(2, first.items().size());
            WebsiteLinkedPunishmentPage second = list(store, OWNER, LinkedAppealScope.ALL, null,
                    first.nextCursor().orElseThrow(), 2);
            assertEquals(1, second.items().size());
            assertTrue(second.nextCursor().isEmpty());
            assertFalse(ids(first).contains(other.punishment()));
            assertFalse(ids(first).contains(second.items().getFirst().candidate().punishmentId()));
            assertEquals("LINKED_ACCOUNT_NOT_FOUND", assertThrows(WebsiteModerationException.class,
                    () -> list(store, OWNER, LinkedAppealScope.ALL, other.player(), null, 100)).code());
            assertEquals("PUNISHMENT_NOT_FOUND", assertThrows(WebsiteModerationException.class,
                    () -> store.submitLinkedAppeal(other.punishment(), ACCOUNT, OWNER, active.player(),
                            REASON, "wrong-punishment", NOW)).code());
            assertEquals("LINKED_ACCOUNT_NOT_FOUND", assertThrows(WebsiteModerationException.class,
                    () -> submit(store, other, OWNER, ACCOUNT, "wrong-owner", NOW)).code());
            assertEquals("INVALID_ACCOUNT_ID", assertThrows(WebsiteModerationException.class,
                    () -> submit(store, expired, OWNER, OTHER_ACCOUNT, "wrong-account", NOW)).code());
            WebsiteAppealSubmission submitted = submit(store, expired, OWNER, ACCOUNT, "expired-first-attempt", NOW);
            assertFalse(submitted.replayed());
            assertEquals(LONG_NAME, submitted.appeal().playerUsername());
            var row = list(store, OWNER, LinkedAppealScope.EXPIRED, expired.player(), null, 100).items().getFirst();
            assertFalse(row.active());
            assertFalse(row.appealable());
            assertEquals(Optional.of(NEXT), row.nextAppealAt());
            WebsiteModerationException cooldown = assertThrows(WebsiteModerationException.class,
                    () -> submit(store, expired, OWNER, ACCOUNT, "expired-second-attempt", NEXT.minusSeconds(1)));
            assertEquals("APPEAL_COOLDOWN", cooldown.code());
            assertEquals(Optional.of(NEXT), cooldown.nextAppealAt());
            WebsiteAppealSubmission next = submit(store, expired, OWNER, ACCOUNT, "expired-second-attempt", NEXT);
            assertNotEquals(submitted.appeal().appealId(), next.appeal().appealId());
        }
    }

    @Test
    void retriesUseOriginalAppealEvenAfterRenameAndRejectRevokedLink() throws SQLException {
        Fixture fixture = seed(20, "OriginalName", "ACTIVE", null);
        try (MariaDbRuntime runtime = MariaDb.initialize(databaseConfig(DATABASE))) {
            var links = runtime.discordModerationPersistenceStore();
            link(links, REPLAY_OWNER, fixture.player());
            WebsiteModerationStore store = runtime.websiteModerationStore(CODE_PROTECTOR);
            WebsiteAppealSubmission first = submit(store, fixture, REPLAY_OWNER, REPLAY_ACCOUNT, "same-key-retry", NOW);
            try (var connection = MariaDbIntegrationSupport.connection(DATABASE);
                 var statement = connection.prepareStatement("""
                         UPDATE players SET current_username = 'RenamedPlayer', lowercase_username = 'renamedplayer'
                         WHERE player_id = ?
                         """)) {
                statement.setBytes(1, MariaDbIntegrationSupport.uuidBytes(fixture.player()));
                assertEquals(1, statement.executeUpdate());
            }
            WebsiteAppealSubmission replay = submit(store, fixture, REPLAY_OWNER, REPLAY_ACCOUNT,
                    "same-key-retry", NOW.plusSeconds(1));
            assertTrue(replay.replayed());
            assertEquals(first.appeal().appealId(), replay.appeal().appealId());
            assertEquals("OriginalName", replay.appeal().playerUsername());
            assertEquals("APPEAL_IDEMPOTENCY_CONFLICT", assertThrows(WebsiteModerationException.class,
                    () -> store.submitLinkedAppeal(fixture.punishment(), REPLAY_ACCOUNT, REPLAY_OWNER,
                            fixture.player(), "Different reason with the same idempotency key.",
                            "same-key-retry", NOW.plusSeconds(2))).code());
            var current = links.currentLink(fixture.player()).orElseThrow();
            links.unlink(REPLAY_OWNER, fixture.player(), current.revision(), "unlink-replay-test", NOW.plusSeconds(3));
            assertTrue(list(store, REPLAY_OWNER, LinkedAppealScope.ALL, null, null, 100).items().isEmpty());
            assertEquals("LINKED_ACCOUNT_NOT_FOUND", assertThrows(WebsiteModerationException.class,
                    () -> submit(store, fixture, REPLAY_OWNER, REPLAY_ACCOUNT, "same-key-retry", NOW.plusSeconds(4))).code());
        }
    }

    @Test
    void concurrentDifferentKeysCannotBothCreateAnAppeal() throws Exception {
        Fixture fixture = seed(30, "ConcurrentPlayer", "ACTIVE", null);
        try (MariaDbRuntime runtime = MariaDb.initialize(databaseConfig(DATABASE));
             var executor = Executors.newFixedThreadPool(2)) {
            link(runtime.discordModerationPersistenceStore(), CONCURRENT_OWNER, fixture.player());
            WebsiteModerationStore store = runtime.websiteModerationStore(CODE_PROTECTOR);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            var first = executor.submit(concurrentSubmission(store, fixture, "parallel-appeal-one", ready, start));
            var second = executor.submit(concurrentSubmission(store, fixture, "parallel-appeal-two", ready, start));
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            List<String> outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
            assertTrue(outcomes.contains("CREATED"));
            assertTrue(outcomes.contains("APPEAL_COOLDOWN"));
            assertEquals(1, store.playerAppeals(CONCURRENT_ACCOUNT, 100, NOW).size());
        }
    }

    private static Callable<String> concurrentSubmission(WebsiteModerationStore store, Fixture fixture,
            String key, CountDownLatch ready, CountDownLatch start) {
        return () -> {
            ready.countDown();
            if (!start.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent test start was not released");
            }
            try {
                submit(store, fixture, CONCURRENT_OWNER, CONCURRENT_ACCOUNT, key, NOW);
                return "CREATED";
            } catch (WebsiteModerationException exception) {
                return exception.code();
            }
        };
    }

    private static WebsiteAppealSubmission submit(WebsiteModerationStore store, Fixture fixture,
            DiscordUserId discord, String account, String key, Instant now) {
        return store.submitLinkedAppeal(fixture.punishment(), account, discord, fixture.player(), REASON, key, now);
    }

    private static WebsiteLinkedPunishmentPage list(WebsiteModerationStore store, DiscordUserId discord,
            LinkedAppealScope scope, UUID player, String cursor, int limit) {
        return store.linkedPunishments(discord, scope, Optional.ofNullable(player), Optional.ofNullable(cursor),
                limit, NOW);
    }

    private static List<UUID> ids(WebsiteLinkedPunishmentPage page) {
        return page.items().stream().map(item -> item.candidate().punishmentId()).toList();
    }

    private static void link(DiscordModerationPersistenceStore links, DiscordUserId discord, UUID player) {
        links.ensureMinecraftSubject(player, NOW.minusSeconds(120));
        links.link(discord, player, DiscordMinecraftLinkSource.DISCORD_CODE, "linked-test:" + player,
                NOW.minusSeconds(60));
    }

    private static Fixture seed(int suffix, String name, String status, Instant expiration) throws SQLException {
        UUID player = new UUID(0L, 1000 + suffix);
        UUID punishment = new UUID(0L, 2000 + suffix);
        CaseId caseId = new CaseId("%016d".formatted(suffix));
        Instant issued = NOW.minusSeconds(300);
        insertPlayer(DATABASE, player, name, issued);
        insertCase(DATABASE, caseId.value(), player, new UUID(0L, 3000 + suffix), "PUBLIC", issued);
        insertSanction(DATABASE, punishment, caseId.value(), player, "BAN", status, issued, expiration);
        return new Fixture(player, punishment, caseId);
    }

    private static PunishmentCodeProtector testProtector() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return new PunishmentCodeProtector(1, new SecretKeySpec(key, "HmacSHA256"));
    }

    private record Fixture(UUID player, UUID punishment, CaseId caseId) {
    }
}
