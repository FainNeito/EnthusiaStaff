package net.enthusia.staff.paper.staff;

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

    private CompletableFuture<Location> destination;
    private CompletableFuture<Boolean> teleport;
    private World cameraWorld;
    private int recoveryTicks;
    private int stableTicks;
    private boolean announced;

    Result tick(Player actor, Player target, boolean owned, Supplier<CompletableFuture<Location>> findTarget) {
        if (teleport != null) {
            if (!teleport.isDone()) {
                return waiting();
            }
            if (!Boolean.TRUE.equals(teleport.getNow(false))) {
                return Result.UNAVAILABLE;
            }
            teleport = null;
        }

        boolean attached = actor.getSpectatorTarget() != null;
        boolean tracked = owned && actor.getWorld() == target.getWorld() && target.isTrackedBy(actor);
        if (attached && tracked && cameraWorld == actor.getWorld()) {
            if (stableTicks < STABLE_TICKS && ++stableTicks == STABLE_TICKS) {
                recoveryTicks = 0;
            }
            return Result.ACTIVE;
        }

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
            destination = null;
        }
        if ((recoveryTicks - 1) % RETRY_INTERVAL != 0) {
            return Result.ACTIVE;
        }
        if (tracked) {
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

        if (owned) {
            Location latest = target.getLocation();
            Location here = actor.getLocation();
            // Nearby targets only need time for chunk/entity tracking. Repeated
            // teleports would restart that process and make a moving target worse.
            if (latest.getWorld() != here.getWorld() || here.distanceSquared(latest) > CATCH_UP_DISTANCE_SQUARED) {
                teleport = actor.teleportAsync(latest);
            }
        } else if (destination == null) {
            destination = findTarget.get();
        } else if (destination.isDone()) {
            Location latest = destination.getNow(null);
            destination = null;
            if (latest == null) {
                return Result.UNAVAILABLE;
            }
            teleport = actor.teleportAsync(latest);
        }
        return Result.ACTIVE;
    }

    private Result waiting() {
        stableTicks = 0;
        return ++recoveryTicks > MAX_RECOVERY_TICKS ? Result.TIMED_OUT : Result.ACTIVE;
    }
}
