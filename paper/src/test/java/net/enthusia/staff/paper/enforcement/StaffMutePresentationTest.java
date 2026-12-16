package net.enthusia.staff.paper.enforcement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Optional;
import net.enthusia.staff.common.CaseId;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class StaffMutePresentationTest {
    private static final CaseId CASE = new CaseId("6H8DRQAPEKWQQGHD");
    private static final Instant NOW = Instant.parse("2026-12-08T21:24:16Z");

    private static String text(Optional<Instant> expiresAt, boolean permanent) {
        return PlainTextComponentSerializer.plainText().serialize(
                StaffMutePresentation.chat("Low-level chat spam", CASE, expiresAt, permanent, NOW));
    }

    @Test
    void temporaryMuteShowsReasonDurationEndAndCase() {
        String shown = text(Optional.of(NOW.plusSeconds(24 * 3600)), false);

        assertTrue(shown.contains("You have been muted for: Low-level chat spam"), shown);
        assertTrue(shown.contains("Duration: 1d 0h 0m"), shown);
        assertTrue(shown.contains("(ends Dec 9, 2026"), shown);
        assertTrue(shown.contains("Case: 6H8DRQAPEKWQQGHD"), shown);
        assertFalse(shown.contains("2026-12-09T"), shown);
    }

    @Test
    void permanentMuteSaysPermanent() {
        String shown = text(Optional.empty(), true);

        assertTrue(shown.contains("Duration: Permanent"), shown);
    }

    @Test
    void unknownLengthOmitsDurationInsteadOfGuessing() {
        String shown = text(Optional.empty(), false);

        assertFalse(shown.contains("Duration:"), shown);
        assertTrue(shown.contains("Case: 6H8DRQAPEKWQQGHD"), shown);
    }

    @Test
    void remainingTimeFormattingMatchesBanScreenStyle() {
        assertTrue(MuteTimeFormat.remaining(NOW, NOW.plusSeconds(90 * 60)).equals("1h 30m"));
        assertTrue(MuteTimeFormat.remaining(NOW, NOW.plusSeconds(30)).equals("Less than 1 minute"));
        assertTrue(MuteTimeFormat.remaining(NOW, NOW.plusSeconds(3 * 24 * 3600 + 2 * 3600)).equals("3d 2h 0m"));
    }
}
