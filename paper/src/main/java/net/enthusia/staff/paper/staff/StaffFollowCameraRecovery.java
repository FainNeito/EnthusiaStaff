package net.enthusia.staff.paper.staff;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * One actor-owned recovery loop per /follow. Never wait on a teleport, start a
 * second one in parallel, or read a target across a Folia region boundary.
 */
final class StaffFollowCameraRecovery {
    private static final int MAX_RECOVERY_TICKS = 100;
    private static final int STABLE_TICKS = 20;
    private static final int RETRY_INTERVAL = 4;
    private static final double CATCH_UP_DISTANCE_SQUARED = 32.0 * 32.0;

    enum Result {
        ACTIVE, FIRST_ATTACHMENT, UNAVAILABLE, TIMED_OUT
    }

    private Optional<CompletableFuture<Location>> destination = Optional.empty();
    private Optional<CompletableFuture<Boolean>> teleport = Optional.empty();
    private World cameraWorld;
    private int recoveryTicks;
    private int stableTicks;
    private boolean announced;

    Result tick(Player actor, Player target, boolean owned, Supplier<CompletableFuture<Location>> findTarget) {
        Result progress = checkTeleport();
        if (progress != Result.ACTIVE || teleport.isPresent()) {
            return progress;
        }
        boolean attached = actor.getSpectatorTarget() != null;
        boolean tracked = owned && actor.getWorld() == target.getWorld() && target.isTrackedBy(actor);
        if (attached && tracked && cameraWorld == actor.getWorld()) {
            return stable();
        }
        return recover(actor, target, attached, tracked, owned, findTarget);
    }

    private Result checkTeleport() {
        if (teleport.isEmpty()) {
            return Result.ACTIVE;
        }
        var pending = teleport.orElseThrow();
        if (!pending.isDone()) {
            return waiting();
        }
        if (!Boolean.TRUE.equals(pending.getNow(false))) {
            return Result.UNAVAILABLE;
        }
        teleport = Optional.empty();
        return Result.ACTIVE;
    }

    private Result stable() {
        if (stableTicks < STABLE_TICKS) {
            stableTicks++;
            if (stableTicks == STABLE_TICKS) {
                recoveryTicks = 0;
            }
        }
        return Result.ACTIVE;
    }

    private Result recover(Player actor, Player target, boolean attached, boolean tracked, boolean owned,
                           Supplier<CompletableFuture<Location>> findTarget) {
        // A dimension switch can clear the client's camera even if the server
        // kept its target. Clear that reference before sending a fresh attach.
        if (attached) {
            actor.setSpectatorTarget(null);
            if (actor.getSpectatorTarget() != null) {
                return Result.UNAVAILABLE;
            }
        }
        if (waiting() == Result.TIMED_OUT) {
            return Result.TIMED_OUT;
        }
        if (owned) {
            destination = Optional.empty();
        }
        if ((recoveryTicks - 1) % RETRY_INTERVAL != 0) {
            return Result.ACTIVE;
        }
        return tracked ? attach(actor, target) : catchUp(actor, target, owned, findTarget);
    }

    private Result attach(Player actor, Player target) {
        actor.setSpectatorTarget(target);
        if (actor.getSpectatorTarget() == target) {
            cameraWorld = actor.getWorld();
            if (!announced) {
                announced = true;
                return Result.FIRST_ATTACHMENT;
            }
        }
        return Result.ACTIVE;
    }

    private Result catchUp(Player actor, Player target, boolean owned,
                           Supplier<CompletableFuture<Location>> findTarget) {
        if (owned) {
            Location latest = target.getLocation();
            Location here = actor.getLocation();
            // Nearby targets only need time for chunk/entity tracking. Repeated
            // teleports would restart that process and make a moving target worse.
            if (latest.getWorld() != here.getWorld() || here.distanceSquared(latest) > CATCH_UP_DISTANCE_SQUARED) {
                teleport = Optional.ofNullable(actor.teleportAsync(latest));
            }
        } else if (destination.isEmpty()) {
            destination = Optional.ofNullable(findTarget.get());
        } else if (destination.orElseThrow().isDone()) {
            Location latest = destination.orElseThrow().getNow(null);
            destination = Optional.empty();
            if (latest == null) {
                return Result.UNAVAILABLE;
            }
            teleport = Optional.ofNullable(actor.teleportAsync(latest));
        }
        return Result.ACTIVE;
    }

    private Result waiting() {
        stableTicks = 0;
        return ++recoveryTicks > MAX_RECOVERY_TICKS ? Result.TIMED_OUT : Result.ACTIVE;
    }
}
