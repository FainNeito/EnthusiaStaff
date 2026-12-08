package net.enthusia.staff.paper.auth;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.auth.ModerationAction;
import net.enthusia.staff.domain.auth.StaffRank;
import org.bukkit.Server;
import org.bukkit.entity.Player;

/**
 * Adds the local Minecraft Staff Mode requirement to an existing rank/action policy.
 *
 * <p>This wrapper is for player-originated Paper mutation paths. It deliberately does not replace
 * the shared authorization policy used by Discord, automated enforcement, or other system actors.
 * Permission/LuckPerms state is therefore not sufficient: a player actor must still have a usable
 * active Staff Mode session when the mutation is authorized.</p>
 *
 * <p>One permission-based exception exists by owner request: a staff member holding
 * {@code enthusiastaff.punish.offduty} may prepare punishment drafts and requests
 * ({@link ModerationAction#ISSUE_POLICY_SANCTION} and
 * {@link ModerationAction#REQUEST_POLICY_SANCTION}) without an active Staff Mode session.
 * This mirrors the {@code /punish} label exemption in StaffDutyCommandGate; every other
 * moderation action still requires active duty. The delegate policy's own rank authorization
 * is unchanged and always runs first.</p>
 */
public final class ActiveDutyAuthorizationPolicy implements AuthorizationPolicy {
    private static final UUID CONSOLE_ACTOR_ID = new UUID(0L, 0L);

    /** Permission that lets a staff member prepare punishments without an active Staff Mode session. */
    public static final String PUNISH_OFF_DUTY_PERMISSION = "enthusiastaff.punish.offduty";

    private final AuthorizationPolicy delegate;
    private final Predicate<UUID> activeDuty;
    private final Predicate<UUID> punishOffDuty;

    public ActiveDutyAuthorizationPolicy(AuthorizationPolicy delegate, Predicate<UUID> activeDuty) {
        this(delegate, activeDuty, id -> false);
    }

    public ActiveDutyAuthorizationPolicy(
            AuthorizationPolicy delegate,
            Predicate<UUID> activeDuty,
            Predicate<UUID> punishOffDuty
    ) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.activeDuty = Objects.requireNonNull(activeDuty, "activeDuty");
        this.punishOffDuty = Objects.requireNonNull(punishOffDuty, "punishOffDuty");
    }

    /** Permission lookup for the off-duty punish exemption against live Bukkit players. */
    public static Predicate<UUID> punishOffDutyPermission(Server server) {
        Objects.requireNonNull(server, "server");
        return id -> {
            Player player = server.getPlayer(id);
            return player != null && player.hasPermission(PUNISH_OFF_DUTY_PERMISSION);
        };
    }

    @Override
    public boolean permits(Actor actor, ModerationAction action) {
        if (actor == null || action == null || !delegate.permits(actor, action)) {
            return false;
        }
        if (actor.rank() == StaffRank.SYSTEM || CONSOLE_ACTOR_ID.equals(actor.id())) {
            return true;
        }
        if (activeDuty.test(actor.id())) {
            return true;
        }
        return (action == ModerationAction.ISSUE_POLICY_SANCTION
                || action == ModerationAction.REQUEST_POLICY_SANCTION)
                && punishOffDuty.test(actor.id());
    }
}
