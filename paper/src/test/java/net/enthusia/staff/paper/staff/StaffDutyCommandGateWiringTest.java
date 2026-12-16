package net.enthusia.staff.paper.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.enthusia.staff.domain.auth.StaffRank;
import org.junit.jupiter.api.Test;

class StaffDutyCommandGateWiringTest {
    private static final Path SOURCE = Path.of(
            "src/main/java/net/enthusia/staff/paper/staff/StaffDutyCommandGate.java"
    );

    @Test
    void offDutyDenialsRetainOnlyRecognizedCommandRoot() {
        assertEquals("ban", StaffDutyCommandGate.commandName("/minecraft:ban Target secret-reason"));
        assertEquals("/ban (arguments withheld)",
                StaffDutyCommandGate.deniedCommandAuditDetail(
                        StaffDutyCommandGate.commandName("/minecraft:ban Target secret-reason")));
        assertEquals("/estaff (arguments withheld)",
                StaffDutyCommandGate.deniedCommandAuditDetail("estaff"));
        assertEquals("/unknown (arguments withheld)",
                StaffDutyCommandGate.deniedCommandAuditDetail(null));
        assertEquals("/unknown (arguments withheld)",
                StaffDutyCommandGate.deniedCommandAuditDetail("auth-with-token-in-command-root"));
    }

    @Test
    void punishOffDutyExemptionRequiresTheDedicatedPermissionAndOnlyCoversPunish() {
        java.util.function.Predicate<String> granted =
                node -> node.equals(StaffDutyCommandGate.PUNISH_OFF_DUTY_PERMISSION);
        java.util.function.Predicate<String> notGranted = node -> false;

        assertTrue(StaffDutyCommandGate.punishExemptOffDuty("punish", granted));
        assertFalse(StaffDutyCommandGate.punishExemptOffDuty("punish", notGranted));
        // The typed sanction labels and other gated commands are never exempted.
        assertFalse(StaffDutyCommandGate.punishExemptOffDuty("ban", granted));
        assertFalse(StaffDutyCommandGate.punishExemptOffDuty("mute", granted));
        assertFalse(StaffDutyCommandGate.punishExemptOffDuty("reports", granted));
        assertFalse(StaffDutyCommandGate.punishExemptOffDuty(null, granted));
    }

    @Test
    void registeredPunishGateHonorsTheForkConfigAndHelperPath() {
        assertTrue(StaffDutyCommandGate.punishAllowedOffDuty("punish", StaffRank.HELPER, () -> true, node -> false));
        assertTrue(StaffDutyCommandGate.punishAllowedOffDuty("punish", StaffRank.MOD, () -> false, node -> false));
        assertFalse(StaffDutyCommandGate.punishAllowedOffDuty("punish", StaffRank.MOD, () -> true, node -> false));
        assertFalse(StaffDutyCommandGate.punishAllowedOffDuty("ban", StaffRank.HELPER, () -> false, node -> true));
    }

    @Test
    void restrictedCommandsAcceptExplicitUnrestrictedIdentityAuthority() throws IOException {
        String source = Files.readString(SOURCE).replace("\r\n", "\n");
        int start = source.indexOf("private boolean requiresOnDuty");
        int end = source.indexOf("private static void deny", start);
        String method = source.substring(start, end);

        assertTrue(method.contains("staffMode.authorityActiveOrUnrestricted(player.getUniqueId())"));
        assertFalse(method.contains("!staffMode.authorityActive(player.getUniqueId())"));
    }
}
