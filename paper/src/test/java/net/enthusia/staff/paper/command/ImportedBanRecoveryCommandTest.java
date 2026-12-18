package net.enthusia.staff.paper.command;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Set;
import java.util.UUID;
import net.enthusia.staff.domain.OperationalMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class ImportedBanRecoveryCommandTest {
    private static final String RECOVERY = "enthusiastaff.sanction.recover-litebans";
    private static final String OWNER = "enthusiastaff.identity.owner";
    private static final UUID PLAYER_ID = UUID.randomUUID();

    @Test
    void onlyOnDutyFounderWithExplicitPermissionCanUseRecovery() {
        var founder = sender(Player.class, Set.of(OWNER, RECOVERY));
        assertTrue(ImportedBanRecoveryCommand.canUse(founder, PLAYER_ID::equals, OperationalMode.ACTIVE));
        assertFalse(ImportedBanRecoveryCommand.canUse(founder, id -> false, OperationalMode.ACTIVE));
        assertFalse(ImportedBanRecoveryCommand.canUse(founder, id -> true, OperationalMode.SHADOW_MIGRATION));
        assertFalse(ImportedBanRecoveryCommand.canUse(sender(Player.class, Set.of(OWNER)),
                id -> true, OperationalMode.ACTIVE));
        for (String lesser : Set.of("enthusiastaff.identity.admin", "enthusiastaff.rank.founder")) {
            assertFalse(ImportedBanRecoveryCommand.canUse(sender(Player.class, Set.of(lesser, RECOVERY)),
                    id -> true, OperationalMode.ACTIVE));
        }
        assertFalse(ImportedBanRecoveryCommand.canUse(sender(CommandSender.class, Set.of(OWNER, RECOVERY)),
                id -> true, OperationalMode.ACTIVE));
    }

    @Test
    void queuedWriteUsesCurrentAuthorityRatherThanThePreviewPermissions() {
        var permissions = new AtomicReference<>(Set.of(OWNER, RECOVERY));
        var session = UUID.randomUUID();
        var now = Instant.parse("2026-12-18T08:18:15Z");
        var expiry = now.plusSeconds(90);
        assertTrue(ImportedBanRecoveryCommand.mayApplyQueued(OperationalMode.ACTIVE, true, session,
                session, now, expiry, () -> permissions.get()::contains));
        permissions.set(Set.of(OWNER));
        assertFalse(ImportedBanRecoveryCommand.mayApplyQueued(OperationalMode.ACTIVE, true, session,
                session, now, expiry, () -> permissions.get()::contains));
        permissions.set(Set.of("enthusiastaff.identity.admin", RECOVERY));
        assertFalse(ImportedBanRecoveryCommand.mayApplyQueued(OperationalMode.ACTIVE, true, session,
                session, now, expiry, () -> permissions.get()::contains));
        assertFalse(ImportedBanRecoveryCommand.mayApplyQueued(OperationalMode.ACTIVE, true, session,
                session, now, expiry, () -> null));
    }

    @Test
    void queuedWriteRequiresSameDutySessionActiveModeAndUnexpiredConfirmation() {
        var session = UUID.randomUUID();
        var now = Instant.parse("2026-12-18T08:18:15Z");
        var expiry = now.plusSeconds(90);
        assertFalse(ImportedBanRecoveryCommand.mayApplyQueued(OperationalMode.ACTIVE, true, session,
                UUID.randomUUID(), now, expiry, () -> Set.of(OWNER, RECOVERY)::contains));
        assertFalse(ImportedBanRecoveryCommand.mayApplyQueued(OperationalMode.ACTIVE, false, session,
                session, now, expiry, () -> Set.of(OWNER, RECOVERY)::contains));
        assertFalse(ImportedBanRecoveryCommand.mayApplyQueued(OperationalMode.ACTIVE, true, session,
                session, expiry, expiry, () -> Set.of(OWNER, RECOVERY)::contains));
        assertFalse(ImportedBanRecoveryCommand.mayApplyQueued(OperationalMode.SHADOW_MIGRATION, true, session,
                session, now, expiry, () -> Set.of(OWNER, RECOVERY)::contains));
    }

    private static CommandSender sender(Class<? extends CommandSender> type, Set<String> permissions) {
        return (CommandSender) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> switch (method.getName()) {
                    case "hasPermission" -> permissions.contains(args[0].toString());
                    case "getUniqueId" -> PLAYER_ID;
                    default -> null;
                });
    }
}
