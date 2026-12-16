package net.enthusia.staff.paper.auth;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.auth.ModerationAction;
import net.enthusia.staff.domain.auth.StaffRank;
import org.bukkit.Server;
import org.bukkit.entity.Player;

/** Combines the rank/action policy, the current duty setting, and scoped off-duty exemptions. */
public final class ActiveDutyAuthorizationPolicy implements AuthorizationPolicy {
    private static final UUID CONSOLE_ACTOR_ID = new UUID(0L, 0L);
    public static final String PUNISH_OFF_DUTY_PERMISSION = "enthusiastaff.punish.offduty";

    private final AuthorizationPolicy delegate;
    private final Predicate<UUID> activeDuty;
    private final BooleanSupplier staffModeRequired;
    private final Predicate<UUID> punishOffDuty;

    public ActiveDutyAuthorizationPolicy(AuthorizationPolicy delegate, Predicate<UUID> activeDuty) {
        this(delegate, activeDuty, () -> true, id -> false);
    }

    public ActiveDutyAuthorizationPolicy(AuthorizationPolicy delegate, Predicate<UUID> activeDuty,
            BooleanSupplier staffModeRequired) {
        this(delegate, activeDuty, staffModeRequired, id -> false);
    }

    public ActiveDutyAuthorizationPolicy(AuthorizationPolicy delegate, Predicate<UUID> activeDuty,
            Predicate<UUID> punishOffDuty) {
        this(delegate, activeDuty, () -> true, punishOffDuty);
    }

    public ActiveDutyAuthorizationPolicy(AuthorizationPolicy delegate, Predicate<UUID> activeDuty,
            BooleanSupplier staffModeRequired, Predicate<UUID> punishOffDuty) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.activeDuty = Objects.requireNonNull(activeDuty, "activeDuty");
        this.staffModeRequired = Objects.requireNonNull(staffModeRequired, "staffModeRequired");
        this.punishOffDuty = Objects.requireNonNull(punishOffDuty, "punishOffDuty");
    }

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
        return !staffModeRequired.getAsBoolean() || activeDuty.test(actor.id()) || canPunishOffDuty(actor, action);
    }

    private boolean canPunishOffDuty(Actor actor, ModerationAction action) {
        return (action == ModerationAction.ISSUE_POLICY_SANCTION || action == ModerationAction.REQUEST_POLICY_SANCTION)
                && (actor.rank() == StaffRank.HELPER || punishOffDuty.test(actor.id()));
    }
}
