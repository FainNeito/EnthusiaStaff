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
        if (teleport.filter(pending -> !pending.isDone()).isPresent()) {
            return waiting();
        }
        if (!finishTeleport()) {
            return Result.UNAVAILABLE;
        }

        boolean attached = actor.getSpectatorTarget() != null;
        boolean tracked = trackingTarget(actor, target, owned);
        if (attachmentStable(actor, attached, tracked)) {
            recordStableTick();
            return Result.ACTIVE;
        }
        if (attached && !clearCamera(actor)) {
            return Result.UNAVAILABLE;
        }
        return recover(actor, target, owned, tracked, findTarget);
    }

    private boolean finishTeleport() {
        if (teleport.isEmpty()) {
            return true;
        }
        if (!Boolean.TRUE.equals(teleport.orElseThrow().getNow(false))) {
            return false;
        }
        teleport = Optional.empty();
        return true;
    }

    private static boolean trackingTarget(Player actor, Player target, boolean owned) {
        return owned && actor.getWorld() == target.getWorld() && target.isTrackedBy(actor);
    }

    private boolean attachmentStable(Player actor, boolean attached, boolean tracked) {
        return attached && tracked && cameraWorld == actor.getWorld();
    }

    private void recordStableTick() {
        if (stableTicks < STABLE_TICKS) {
            stableTicks++;
            if (stableTicks == STABLE_TICKS) {
                recoveryTicks = 0;
            }
        }
    }

    private static boolean clearCamera(Player actor) {
        // A dimension switch can clear the client's camera even if the server
        // kept its target. Clear that reference before sending a fresh attach.
        actor.setSpectatorTarget(null);
        return actor.getSpectatorTarget() == null;
    }

    private Result recover(
            Player actor, Player target, boolean owned, boolean tracked, Supplier<CompletableFuture<Location>> findTarget
    ) {
        if (waiting() == Result.TIMED_OUT) {
            return Result.TIMED_OUT;
        }
        if (owned) {
            destination = Optional.empty();
        }
        if ((recoveryTicks - 1) % RETRY_INTERVAL != 0) {
            return Result.ACTIVE;
        }
        if (tracked) {
            return attachCamera(actor, target);
        }
        if (!owned) {
            return locateAndTeleport(actor, findTarget);
        }
        catchUpIfDistant(actor, target);
        return Result.ACTIVE;
    }

    private Result attachCamera(Player actor, Player target) {
        actor.setSpectatorTarget(target);
        if (actor.getSpectatorTarget() != target) {
            return Result.ACTIVE;
        }
        cameraWorld = actor.getWorld();
        if (announced) {
            return Result.ACTIVE;
        }
        announced = true;
        return Result.FIRST_ATTACHMENT;
    }

    private void catchUpIfDistant(Player actor, Player target) {
        Location latest = target.getLocation();
        Location here = actor.getLocation();
        // Nearby targets only need time for chunk/entity tracking. Repeated
        // teleports would restart that process and make a moving target worse.
        if (latest.getWorld() != here.getWorld() || here.distanceSquared(latest) > CATCH_UP_DISTANCE_SQUARED) {
            startTeleport(actor, latest);
        }
    }

    private Result locateAndTeleport(Player actor, Supplier<CompletableFuture<Location>> findTarget) {
        if (destination.isEmpty()) {
            destination = Optional.ofNullable(findTarget.get());
            return Result.ACTIVE;
        }
        var pending = destination.orElseThrow();
        if (!pending.isDone()) {
            return Result.ACTIVE;
        }
        Location latest = pending.getNow(null);
        destination = Optional.empty();
        if (latest == null) {
            return Result.UNAVAILABLE;
        }
        startTeleport(actor, latest);
        return Result.ACTIVE;
    }

    private void startTeleport(Player actor, Location latest) {
        teleport = Optional.ofNullable(actor.teleportAsync(latest));
    }

    private Result waiting() {
        stableTicks = 0;
        return ++recoveryTicks > MAX_RECOVERY_TICKS ? Result.TIMED_OUT : Result.ACTIVE;
    }
}
