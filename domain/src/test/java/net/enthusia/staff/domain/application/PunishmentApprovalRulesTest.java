package net.enthusia.staff.domain.application;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.escalation.PunishmentStep;
import net.enthusia.staff.domain.escalation.ReasonPolicy;
import net.enthusia.staff.domain.sanction.SanctionLength;
import net.enthusia.staff.domain.sanction.SanctionSpec;
import net.enthusia.staff.domain.sanction.SanctionType;
import org.junit.jupiter.api.Test;

final class PunishmentApprovalRulesTest {
    private static final List<SanctionSpec> TEMPORARY = List.of(new SanctionSpec(
            SanctionType.MUTE,
            SanctionLength.temporary(Duration.ofHours(1))
    ));
    private static final List<SanctionSpec> PERMANENT = List.of(new SanctionSpec(
            SanctionType.NETWORK_BAN,
            SanctionLength.permanent()
    ));

    @Test
    void developerActionsAlwaysRequireApproval() {
        assertTrue(PunishmentApprovalRules.requiresApproval(StaffRank.DEVELOPER, TEMPORARY));
    }

    @Test
    void helperCanApplyConfiguredMutesKicksAndReputationRestrictions() {
        assertFalse(PunishmentApprovalRules.requiresApproval(StaffRank.HELPER, TEMPORARY));
        assertFalse(PunishmentApprovalRules.requiresApproval(StaffRank.HELPER, List.of(
                new SanctionSpec(SanctionType.KICK, SanctionLength.instant()),
                new SanctionSpec(SanctionType.REPUTATION_BLACKLIST, SanctionLength.temporary(Duration.ofDays(7)))
        )));
        assertTrue(PunishmentApprovalRules.requiresApproval(StaffRank.HELPER, PERMANENT));
        assertTrue(PunishmentApprovalRules.requiresApproval(StaffRank.HELPER, List.of(
                TEMPORARY.getFirst(), PERMANENT.getFirst()
        )));
        assertTrue(PunishmentApprovalRules.requiresApproval(StaffRank.HELPER, TEMPORARY, List.of(
                new SanctionSpec(SanctionType.MUTE, SanctionLength.temporary(Duration.ofHours(2)))
        )));
    }

    @Test
    void customDurationIsDetectedAgainstEveryConfiguredStepNotOnlySelectedShape() {
        List<SanctionSpec> sevenDayMute = List.of(new SanctionSpec(
                SanctionType.MUTE,
                SanctionLength.temporary(Duration.ofDays(7))
        ));
        ReasonPolicy policy = new ReasonPolicy(
                "chat.test",
                "chat",
                "Test reason",
                10,
                false,
                List.of(
                        new PunishmentStep(0, "Warning", List.of(
                                new SanctionSpec(SanctionType.WARNING, SanctionLength.instant())
                        )),
                        new PunishmentStep(1, "Seven day mute", sevenDayMute)
                )
        );
        List<SanctionSpec> threeDayMute = List.of(new SanctionSpec(
                SanctionType.MUTE,
                SanctionLength.temporary(Duration.ofDays(3))
        ));

        assertTrue(PunishmentApprovalRules.isCustomDuration(policy, threeDayMute));
        assertFalse(PunishmentApprovalRules.isCustomDuration(policy, sevenDayMute));
    }

    @Test
    void moderatorAndHigherActionsDoNotRequireApproval() {
        assertFalse(PunishmentApprovalRules.requiresApproval(StaffRank.MOD, PERMANENT));
        assertFalse(PunishmentApprovalRules.requiresApproval(StaffRank.ADMIN, PERMANENT));
        assertFalse(PunishmentApprovalRules.requiresApproval(StaffRank.FOUNDER, PERMANENT));
    }
}
