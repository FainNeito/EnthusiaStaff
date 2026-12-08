package net.enthusia.staff.paper.auth;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.auth.ModerationAction;
import net.enthusia.staff.domain.auth.StaffRank;

/**
 * Applies the Staff Mode requirement after the rank/action policy grants access.
 * The requirement is evaluated at authorization time so it can follow a configuration reload.
 */
public final class ActiveDutyAuthorizationPolicy implements AuthorizationPolicy {
    private static final UUID CONSOLE_ACTOR_ID = new UUID(0L, 0L);

    private final AuthorizationPolicy delegate;
    private final Predicate<UUID> activeDuty;
    private final BooleanSupplier staffModeRequired;

    public ActiveDutyAuthorizationPolicy(AuthorizationPolicy delegate, Predicate<UUID> activeDuty) {
        this(delegate, activeDuty, () -> true);
    }

    public ActiveDutyAuthorizationPolicy(
            AuthorizationPolicy delegate,
            Predicate<UUID> activeDuty,
            BooleanSupplier staffModeRequired
    ) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.activeDuty = Objects.requireNonNull(activeDuty, "activeDuty");
        this.staffModeRequired = Objects.requireNonNull(staffModeRequired, "staffModeRequired");
    }

    @Override
    public boolean permits(Actor actor, ModerationAction action) {
        if (actor == null || action == null || !delegate.permits(actor, action)) {
            return false;
        }
        if (actor.rank() == StaffRank.SYSTEM || CONSOLE_ACTOR_ID.equals(actor.id())) {
            return true;
        }
        if (actor.rank() == StaffRank.HELPER
                && (action == ModerationAction.ISSUE_POLICY_SANCTION
                    || action == ModerationAction.REQUEST_POLICY_SANCTION)) {
            return true;
        }
        return !staffModeRequired.getAsBoolean() || activeDuty.test(actor.id());
    }
}
