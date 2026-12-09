package net.enthusia.staff.paper.enforcement;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Player-facing mute time formatting, mirroring the Velocity ban disconnect
 * renderer so a mute reads the same way everywhere: a compact remaining
 * duration plus the end instant in Eastern time — never a raw ISO-8601
 * instant with nanoseconds.
 */
final class MuteTimeFormat {
    private static final ZoneId EASTERN = ZoneId.of("America/New_York");
    private static final DateTimeFormatter END_TIME = DateTimeFormatter
            .ofPattern("MMM d, uuuu 'at' h:mm:ss a z", Locale.US)
            .withZone(EASTERN);

    private MuteTimeFormat() {}

    static String endTime(Instant end) {
        return END_TIME.format(end);
    }

    /** Deliberately omits seconds, matching the disconnect screen. */
    static String remaining(Instant now, Instant end) {
        long seconds = Duration.between(now, end).getSeconds();
        if (seconds <= 0) {
            return "Ending now";
        }
        if (seconds < 60) {
            return "Less than 1 minute";
        }
        long minutes = seconds / 60;
        long days = minutes / (24 * 60);
        long hours = (minutes / 60) % 24;
        long remainderMinutes = minutes % 60;
        if (days > 0) {
            return days + "d " + hours + "h " + remainderMinutes + "m";
        }
        if (minutes >= 60) {
            return hours + "h " + remainderMinutes + "m";
        }
        return minutes + "m";
    }
}
