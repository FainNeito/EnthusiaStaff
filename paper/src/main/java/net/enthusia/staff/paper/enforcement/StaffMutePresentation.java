package net.enthusia.staff.paper.enforcement;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import net.enthusia.staff.common.CaseId;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;

/**
 * Tells a player they have just been muted, in the same visual language as
 * StaffWarningPresentation: a banner with the reason, how long the mute
 * lasts, when it ends, and the case ID. Before this existed a mute applied
 * silently — the player's first feedback was the block message on their
 * next chat attempt.
 */
final class StaffMutePresentation {
    private StaffMutePresentation() {}

    static void show(
            Player player, String reason, CaseId caseId,
            Optional<Instant> expiresAt, boolean permanent, Instant now
    ) {
        player.sendMessage(chat(reason, caseId, expiresAt, permanent, now));
        player.showTitle(Title.title(
                Component.text("🔇 MUTED 🔇", NamedTextColor.RED, TextDecoration.BOLD),
                Component.text("For: " + reason, NamedTextColor.YELLOW, TextDecoration.BOLD),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(6), Duration.ofMillis(800))));
        player.playSound(player.getLocation(), "minecraft:block.note_block.pling", 1.0f, 0.8f);
    }

    static Component chat(
            String reason, CaseId caseId, Optional<Instant> expiresAt, boolean permanent, Instant now
    ) {
        Component message = Component.newline()
                .append(Component.text("━━━━━━━━━━ 🔇 MUTED 🔇 ━━━━━━━━━━", NamedTextColor.GOLD, TextDecoration.BOLD))
                .append(Component.newline())
                .append(Component.text("You have been muted for: ", NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.text(reason, NamedTextColor.YELLOW, TextDecoration.BOLD))
                .append(Component.newline());
        if (permanent) {
            message = message
                    .append(Component.text("Duration: ", NamedTextColor.RED, TextDecoration.BOLD))
                    .append(Component.text("Permanent", NamedTextColor.YELLOW))
                    .append(Component.newline());
        } else if (expiresAt.isPresent()) {
            // A missing expiry with permanent=false means the length is unknown
            // (cross-server notification); the duration line is then omitted
            // rather than guessed.
            Instant end = expiresAt.orElseThrow();
            message = message
                    .append(Component.text("Duration: ", NamedTextColor.RED, TextDecoration.BOLD))
                    .append(Component.text(MuteTimeFormat.remaining(now, end)
                            + " (ends " + MuteTimeFormat.endTime(end) + ")", NamedTextColor.YELLOW))
                    .append(Component.newline());
        }
        return message
                .append(Component.text("Case: " + caseId, NamedTextColor.AQUA))
                .append(Component.newline())
                .append(Component.text("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━", NamedTextColor.GOLD, TextDecoration.BOLD))
                .append(Component.newline());
    }
}
