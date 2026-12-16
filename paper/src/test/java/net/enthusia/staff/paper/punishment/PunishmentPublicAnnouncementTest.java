package net.enthusia.staff.paper.punishment;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import net.enthusia.staff.domain.sanction.SanctionLength;
import net.enthusia.staff.domain.sanction.SanctionSpec;
import net.enthusia.staff.domain.sanction.SanctionType;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.format.TextColor;
import org.junit.jupiter.api.Test;

class PunishmentPublicAnnouncementTest {
    @Test
    void announcementUsesTheServerPalette() {
        var message = PunishmentPublicAnnouncement.message("TestPlayer",
                List.of(new SanctionSpec(SanctionType.WARNING, SanctionLength.instant())), "Example");
        assertEquals(TextColor.color(0xFFCF1F), message.color());
        assertTrue(message.children().stream().anyMatch(part -> TextColor.color(0xB91C1C).equals(part.color())));
    }

    @Test
    void permanentIdentityBanIsAnnouncedSimplyAsABan() {
        String visible = plain(List.of(new SanctionSpec(
                SanctionType.NETWORK_IDENTITY_BAN, SanctionLength.permanent()
        )), "Ban evasion");
        assertTrue(visible.contains("PUBLIC PUNISHMENT"));
        assertTrue(visible.contains("TestPlayer received a ban."));
        assertTrue(visible.contains("Reason: Ban evasion"));
        assertTrue(visible.contains("Duration: Permanent"));
        assertFalse(visible.toLowerCase().contains("ip ban"));
        assertFalse(visible.contains("NETWORK_IDENTITY_BAN"));
    }

    @Test
    void warningsRemainLegibleAndReasonCannotInjectMultipleLines() {
        String visible = plain(List.of(new SanctionSpec(SanctionType.WARNING, SanctionLength.instant())),
                "Cheating\nFAKE ANNOUNCEMENT");
        assertTrue(visible.contains("received a warning."));
        assertTrue(visible.contains("Reason: Cheating FAKE ANNOUNCEMENT"));
        assertFalse(visible.contains("Reason: Cheating\\n"));
        assertFalse(visible.contains("Duration:"));
    }

    @Test
    void timedMuteShowsTheIssuedDuration() {
        String visible = plain(List.of(new SanctionSpec(
                SanctionType.MUTE, SanctionLength.temporary(Duration.ofDays(1).plusHours(2).plusMinutes(30))
        )), "Example");
        assertTrue(visible.contains("TestPlayer received a mute."));
        assertTrue(visible.contains("Duration: 1 day 2 hours 30 minutes"));
    }

    @Test
    void combinedNoticeKeepsLengthsAttachedToPublicActionNames() {
        String visible = plain(List.of(
                new SanctionSpec(SanctionType.WARNING, SanctionLength.instant()),
                new SanctionSpec(SanctionType.MUTE, SanctionLength.temporary(Duration.ofMinutes(30))),
                new SanctionSpec(SanctionType.NETWORK_IDENTITY_BAN, SanctionLength.permanent())
        ), "Example");
        assertTrue(visible.contains("received a warning + a mute + a ban."));
        assertTrue(visible.contains("Duration: mute: 30 minutes; ban: Permanent"));
    }

    private static String plain(List<SanctionSpec> sanctions, String reason) {
        return PlainTextComponentSerializer.plainText().serialize(
                PunishmentPublicAnnouncement.message("TestPlayer", sanctions, reason)
        );
    }
}
