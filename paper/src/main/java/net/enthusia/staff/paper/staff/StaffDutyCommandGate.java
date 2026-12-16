package net.enthusia.staff.paper.staff;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.paper.auth.PaperStaffRankResolver;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

/**
 * Enforces the normal Staff Mode authority boundary for staff commands.
 *
 * <p>Ordinary staff need an authoritative Staff Mode session. Explicit unrestricted identities
 * are the deliberate exception: their permanent duty context also bypasses this defense-in-depth
 * command gate.</p>
 *
 * <p>One permission-based exception exists by owner request: a staff member holding
 * {@code enthusiastaff.punish.offduty} may use {@code /punish} without an active Staff Mode
 * session. The exemption covers the {@code /punish} label only; the typed sanction labels
 * ({@code /ban}, {@code /mute}, ...) and every other gated command still require active duty.
 * The punishment pipeline's own rank authorization and audit logging are unchanged.</p>
 *
 * <p>This is defense-in-depth alongside the LuckPerms {@code staff-duty} context
 * (LuckPermsStaffDutyContext): it applies even when the permission backend is not
 * context-configured. Non-staff players are never affected; their normal permission checks run
 * untouched.
 */
public final class StaffDutyCommandGate implements Listener {
    /** Staff-authority commands that require an active staff-mode session. */
    private static final Set<String> ON_DUTY_COMMANDS = Set.of(
            "punish", "ban", "mute", "warn", "kick", "ipban",
            "removepunishment", "unban", "unmute", "removewarning", "unwarn",
            "reports", "aireview", "inspect", "invsee", "endersee",
            "alts", "alt", "client", "freeze", "unfreeze",
            "case", "fakebase", "cheattester", "stafftools", "follow", "staffwho");

    /** The one command that may be exempted from the duty gate by permission. */
    private static final String PUNISH_COMMAND = "punish";

    /** Permission that lets a staff member use /punish without an active Staff Mode session. */
    static final String PUNISH_OFF_DUTY_PERMISSION = "enthusiastaff.punish.offduty";

    /** Commands that always work off duty: going on/off duty, vanish, and staff chat. */
    private static final String DUTY_COMMAND = "staff";
    private static final String VANISH_COMMAND = "vanish";
    private static final String STAFF_CHAT_COMMAND = "staffchat";
    private static final String ESTAFF_COMMAND = "estaff";

    private final StaffModeManager staffMode;
    private final BooleanSupplier punishRequiresStaffMode;

    public StaffDutyCommandGate(StaffModeManager staffMode, BooleanSupplier punishRequiresStaffMode) {
        this.staffMode = Objects.requireNonNull(staffMode, "staffMode");
        this.punishRequiresStaffMode = Objects.requireNonNull(punishRequiresStaffMode, "punishRequiresStaffMode");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        StaffRank rank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        if (rank == null) {
            return;
        }
        String message = event.getMessage();
        String name = commandName(message);
        if (isAlwaysAllowed(name)) {
            return; // going on/off duty, vanish, and staff chat work off duty
        }
        if (requiresOnDuty(name, message, player, rank)) {
            deny(event, player);
            // The rejected command never reaches the ordinary uncancelled-command
            // listener. Record its known root only; never retain arguments.
            staffMode.logStaffAction(player, "staff-command-denied-off-duty",
                    deniedCommandAuditDetail(name));
        }
    }

    static String deniedCommandAuditDetail(String name) {
        if (name != null && (ON_DUTY_COMMANDS.contains(name) || ESTAFF_COMMAND.equals(name))) {
            return "/" + name + " (arguments withheld)";
        }
        return "/unknown (arguments withheld)";
    }

    private static boolean isAlwaysAllowed(String name) {
        return DUTY_COMMAND.equals(name) || VANISH_COMMAND.equals(name) || STAFF_CHAT_COMMAND.equals(name);
    }

    private boolean requiresOnDuty(String name, String message, Player player, StaffRank rank) {
        if (ESTAFF_COMMAND.equals(name)) {
            return isReloadSubcommand(message)
                    && !staffMode.authorityActiveOrUnrestricted(player.getUniqueId());
        }
        return ON_DUTY_COMMANDS.contains(name)
                && !staffMode.authorityActiveOrUnrestricted(player.getUniqueId())
                && !punishAllowedOffDuty(name, rank, punishRequiresStaffMode, player::hasPermission);
    }

    static boolean punishAllowedOffDuty(String name, StaffRank rank, BooleanSupplier requiresStaffMode,
            java.util.function.Predicate<String> permissions) {
        return PUNISH_COMMAND.equals(name)
                && (rank == StaffRank.HELPER || !requiresStaffMode.getAsBoolean() || punishExemptOffDuty(name, permissions));
    }

    /** Only the /punish label is exempt, and only for holders of the dedicated permission. */
    static boolean punishExemptOffDuty(String name, java.util.function.Predicate<String> permissions) {
        return PUNISH_COMMAND.equals(name) && permissions.test(PUNISH_OFF_DUTY_PERMISSION);
    }

    private static void deny(PlayerCommandPreprocessEvent event, Player player) {
        event.setCancelled(true);
        player.sendMessage(StaffMessageStyle.style(Component.text(
                "That command requires active staff mode. Use /staff to go on duty first.")));
    }

    private static boolean isReloadSubcommand(String message) {
        String[] parts = message.trim().split("\\s+");
        return parts.length > 1 && "reload".equalsIgnoreCase(parts[1]);
    }

    static String commandName(String message) {
        String stripped = message.startsWith("/") ? message.substring(1) : message;
        int space = stripped.indexOf(' ');
        String label = space < 0 ? stripped : stripped.substring(0, space);
        int namespaced = label.indexOf(':');
        String name = namespaced < 0 ? label : label.substring(namespaced + 1);
        return name.toLowerCase(Locale.ROOT);
    }
}
