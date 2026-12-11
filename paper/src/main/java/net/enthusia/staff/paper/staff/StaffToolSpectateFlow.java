package net.enthusia.staff.paper.staff;

import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Scheduler-safe follow/spectate orchestration used by {@link StaffToolDispatcher}. */
final class StaffToolSpectateFlow {
    private static final String SPECTATE_EXEMPT_PERMISSION = "enthusiastaff.stafftools.spectate-exempt";

    private static final double FOLLOW_REFRESH_DISTANCE_SQUARED = 2.25;
    private final Map<UUID, FollowSession> follows = new ConcurrentHashMap<>();
    private final Map<UUID, CameraFollow> cameraFollows = new ConcurrentHashMap<>();
    private final Plugin plugin;
    private final Predicate<Player> actorAuthorized;
    private final Predicate<UUID> vanished;

    StaffToolSpectateFlow(
            Plugin plugin,
            Predicate<Player> actorAuthorized,
            Predicate<UUID> vanished
    ) {
        this.plugin = java.util.Objects.requireNonNull(plugin, "plugin");
        this.actorAuthorized = java.util.Objects.requireNonNull(actorAuthorized, "actorAuthorized");
        this.vanished = java.util.Objects.requireNonNull(vanished, "vanished");
    }

    void beginFollow(Player actor, UUID targetId) {
        stop(actor);
        CameraFollow camera = new CameraFollow(actor, plugin.getServer().getPlayer(targetId));
        cameraFollows.put(actor.getUniqueId(), camera);
        begin(actor, targetId, camera);
    }

    void begin(Player actor, UUID targetId) {
        stop(actor);
        begin(actor, targetId, null);
    }

    private void begin(Player actor, UUID targetId, CameraFollow camera) {
        UUID actorId = actor.getUniqueId();
        onEntity(
                targetId,
                target -> inspectTarget(actorId, target, camera),
                () -> failure(actorId, camera, "That player is no longer online.")
        );
    }

    private void inspectTarget(UUID actorId, Player target, CameraFollow camera) {
        if (camera != null && !sameConnection(camera.target, target)) {
            failure(actorId, camera, "Follow was cancelled because the target connection changed.");
            return;
        }
        if (!targetEligible(target)) {
            failure(actorId, camera, "That target is protected from staff follow/spectate tools.");
            return;
        }
        TargetSnapshot snapshot = new TargetSnapshot(
                target.getUniqueId(),
                target.getName(),
                target.getLocation().clone(),
                target,
                camera
        );
        onEntity(actorId, actor -> followSnapshot(actor, snapshot), () -> forget(actorId, camera));
    }

    private void followSnapshot(Player actor, TargetSnapshot target) {
        if (!canContinue(actor, target.camera())) {
            return;
        }
        UUID actorId = actor.getUniqueId();
        onEntity(
                target.playerId(),
                liveTarget -> revalidateBeforeTeleport(actorId, target, liveTarget),
                () -> failure(actorId, target.camera(), "Follow/Spectate was cancelled because that target is no longer online.")
        );
    }

    private void revalidateBeforeTeleport(UUID actorId, TargetSnapshot snapshot, Player liveTarget) {
        if (connectionChanged(snapshot, liveTarget)) {
            failure(actorId, snapshot.camera(), "Follow/Spectate was cancelled because the target connection changed.");
            return;
        }
        if (!targetEligible(liveTarget)) {
            failure(actorId, snapshot.camera(), "Follow/Spectate was cancelled because that target became protected.");
            return;
        }
        TargetSnapshot current = snapshot.withLocation(liveTarget.getLocation().clone());
        onEntity(actorId, actor -> beginTeleport(actor, current), () -> forget(actorId, current.camera()));
    }

    private void beginTeleport(Player actor, TargetSnapshot target) {
        if (!canContinue(actor, target.camera())) {
            return;
        }
        UUID actorId = actor.getUniqueId();
        if (target.camera() != null && !targetStillAvailable(target)) {
            failure(actorId, target.camera(), "Follow was cancelled because the target left or became protected.");
            return;
        }
        try {
            actor.teleportAsync(target.location()).whenComplete(
                    (success, failure) -> finishTeleport(actorId, target, success, failure)
            );
        } catch (RuntimeException exception) {
            failure(actorId, target.camera(), "Follow/Spectate teleport failed safely.");
        }
    }

    private void finishTeleport(UUID actorId, TargetSnapshot target, Boolean success, Throwable failure) {
        if (failure != null || !Boolean.TRUE.equals(success)) {
            failure(actorId, target.camera(), "Follow/Spectate teleport failed safely.");
            return;
        }
        onEntity(actorId, actor -> prepareAttachment(actor, target), () -> forget(actorId, target.camera()));
    }

    private void prepareAttachment(Player actor, TargetSnapshot target) {
        if (!canContinue(actor, target.camera())) {
            return;
        }
        if (target.camera() == null && actor.getGameMode() != GameMode.SPECTATOR) {
            beginContinuousFollow(actor, target);
            return;
        }
        UUID actorId = actor.getUniqueId();
        onEntity(
                target.playerId(),
                liveTarget -> revalidateBeforeAttachment(actorId, target, liveTarget),
                () -> failure(actorId, target.camera(), "Teleported to the last safe target location; direct spectating is unavailable.")
        );
    }

    /** Non-spectator Staff Mode retains its configured game mode while following. */
    private void beginContinuousFollow(Player actor, TargetSnapshot target) {
        FollowSession session = new FollowSession(target);
        follows.put(actor.getUniqueId(), session);
        try {
            actor.getScheduler().runAtFixedRate(plugin,
                    task -> followTick(actor, session, task::cancel),
                    () -> follows.remove(actor.getUniqueId(), session), 5L, 5L);
            actor.sendMessage(StaffMessageStyle.style(Component.text(
                    "Following " + target.name() + ". Right-click air with the Follow tool to stop.",
                    NamedTextColor.GREEN)));
        } catch (RuntimeException exception) {
            follows.remove(actor.getUniqueId(), session);
            actor.sendMessage(StaffMessageStyle.style(Component.text(
                    "Unable to keep following this player; no continuous follow was started.",
                    StaffMessageStyle.THEME_CRIMSON)));
        }
    }

    boolean stop(Player actor) {
        UUID actorId = actor.getUniqueId();
        boolean continuous = follows.remove(actorId) != null;
        return stopCamera(actor) || continuous;
    }

    boolean stopCamera(Player actor) {
        CameraFollow camera = cameraFollows.get(actor.getUniqueId());
        if (camera == null || !sameConnection(camera.actor, actor)) {
            return false;
        }
        finishCamera(actor, camera);
        return true;
    }

    private void followTick(Player actor, FollowSession session, Runnable cancel) {
        if (follows.get(actor.getUniqueId()) != session) {
            cancel.run();
            return;
        }
        if (!actorAuthorized.test(actor)) {
            stopFollow(actor.getUniqueId(), session, "Follow ended: staff authorization changed.");
            cancel.run();
            return;
        }
        if (!session.inFlight.compareAndSet(false, true)) {
            return;
        }
        UUID actorId = actor.getUniqueId();
        TargetSnapshot target = session.target;
        onEntity(target.playerId(),
                live -> {
                    if (connectionChanged(target, live) || !targetEligible(live)) {
                        stopFollow(actorId, session, "Follow ended: the target disconnected or is protected.");
                        return;
                    }
                    Location where = live.getLocation().clone();
                    onEntity(actorId, current -> followToPosition(current, session, where),
                            () -> follows.remove(actorId, session));
                },
                () -> stopFollow(actorId, session, "Follow ended: the player left the server."));
    }

    private void followToPosition(Player actor, FollowSession session, Location where) {
        if (!followStillAuthorized(actor, session) || closeEnough(actor.getLocation(), where)) {
            session.inFlight.set(false);
            return;
        }
        try {
            actor.teleportAsync(where).whenComplete((success, failure) -> {
                session.inFlight.set(false);
                if (failure != null || !Boolean.TRUE.equals(success)) {
                    stopFollow(actor.getUniqueId(), session, "Follow ended: teleport failed.");
                }
            });
        } catch (RuntimeException exception) {
            stopFollow(actor.getUniqueId(), session, "Follow ended: teleport could not be scheduled.");
        }
    }

    private boolean followStillAuthorized(Player actor, FollowSession session) {
        if (follows.get(actor.getUniqueId()) == session && actorAuthorized.test(actor)) {
            return true;
        }
        follows.remove(actor.getUniqueId(), session);
        return false;
    }

    private static boolean closeEnough(Location current, Location target) {
        return current.getWorld() != null && current.getWorld() == target.getWorld()
                && current.distanceSquared(target) < FOLLOW_REFRESH_DISTANCE_SQUARED;
    }

    private void stopFollow(UUID actorId, FollowSession session, String reason) {
        if (follows.remove(actorId, session)) {
            message(actorId, reason);
        }
        session.inFlight.set(false);
    }

    private static final class FollowSession {
        private final TargetSnapshot target;
        private final AtomicBoolean inFlight = new AtomicBoolean();
        private FollowSession(TargetSnapshot target) {
            this.target = target;
        }
    }

    private void revalidateBeforeAttachment(UUID actorId, TargetSnapshot snapshot, Player liveTarget) {
        if (connectionChanged(snapshot, liveTarget)) {
            failure(actorId, snapshot.camera(), "Teleported safely; direct spectating was cancelled because the target connection changed.");
            return;
        }
        if (!targetEligible(liveTarget)) {
            failure(actorId, snapshot.camera(), "Teleported to the last safe target location; direct spectating is no longer available.");
            return;
        }
        onEntity(actorId, actor -> attach(actor, snapshot), () -> forget(actorId, snapshot.camera()));
    }

    private void attach(Player actor, TargetSnapshot snapshot) {
        CameraFollow camera = snapshot.camera();
        if (!canContinue(actor, camera)) {
            return;
        }
        Player currentTarget = plugin.getServer().getPlayer(snapshot.playerId());
        if (currentTarget == null || connectionChanged(snapshot, currentTarget)) {
            forget(actor.getUniqueId(), camera);
            actor.sendMessage(StaffMessageStyle.style(Component.text(
                    "Direct spectating was cancelled because the target connection changed.",
                    StaffMessageStyle.THEME_GOLD
            )));
            return;
        }
        if (vanished.test(snapshot.playerId())) {
            forget(actor.getUniqueId(), camera);
            actor.sendMessage(StaffMessageStyle.style(Component.text(
                    "Direct spectating was cancelled because that target entered vanish.",
                    StaffMessageStyle.THEME_GOLD
            )));
            return;
        }
        try {
            if (camera != null) {
                camera.previousMode = actor.getGameMode();
                if (camera.previousMode != GameMode.SPECTATOR) {
                    actor.setGameMode(GameMode.SPECTATOR);
                }
                if (actor.getGameMode() != GameMode.SPECTATOR) {
                    throw new IllegalStateException("Spectator transition was denied");
                }
                if (monitorAttachment(actor, snapshot)) {
                    updateCamera(actor, snapshot);
                }
                return;
            }
            actor.setSpectatorTarget(currentTarget);
            if (monitorAttachment(actor, snapshot)) {
                actor.sendMessage(StaffMessageStyle.style(Component.text(
                        "Now spectating " + snapshot.name() + ".", NamedTextColor.GREEN)));
            }
        } catch (RuntimeException exception) {
            finishCamera(actor, camera);
            actor.sendMessage(StaffMessageStyle.style(Component.text(
                    "Teleported to " + snapshot.name() + "; direct spectator attachment was unavailable.",
                    StaffMessageStyle.THEME_GOLD
            )));
        }
    }

    private boolean monitorAttachment(Player actor, TargetSnapshot snapshot) {
        try {
            var task = actor.getScheduler().runAtFixedRate(
                    plugin,
                    tick -> monitorAttachmentTick(actor, snapshot, tick::cancel),
                    () -> forget(actor.getUniqueId(), snapshot.camera()),
                    1L,
                    1L
            );
            if (task != null) {
                return true;
            }
            throw new IllegalStateException("Spectator monitor was not scheduled");
        } catch (RuntimeException exception) {
            if (snapshot.camera() == null) {
                detach(actor);
            } else {
                finishCamera(actor, snapshot.camera());
            }
            actor.sendMessage(StaffMessageStyle.style(Component.text(
                    "Direct spectating was cancelled because its safety monitor could not start.",
                    StaffMessageStyle.THEME_CRIMSON
            )));
            return false;
        }
    }

    private void monitorAttachmentTick(Player actor, TargetSnapshot snapshot, Runnable cancelTask) {
        if (snapshot.camera() != null) {
            if (!updateCamera(actor, snapshot)) {
                cancelTask.run();
            }
            return;
        }
        if (actor.getGameMode() != GameMode.SPECTATOR
                || !sameConnection(snapshot.connection(), actor.getSpectatorTarget())) {
            finishCamera(actor, snapshot.camera());
            cancelTask.run();
            return;
        }
        if (!actorAuthorized.test(actor)) {
            detach(actor);
            finishCamera(actor, snapshot.camera());
            actor.sendMessage(StaffMessageStyle.style(Component.text(
                    "Follow/Spectate was cancelled because your staff session or permission changed.",
                    StaffMessageStyle.THEME_CRIMSON
            )));
            cancelTask.run();
            return;
        }
        if (vanished.test(snapshot.playerId())) {
            detach(actor);
            finishCamera(actor, snapshot.camera());
            actor.sendMessage(StaffMessageStyle.style(Component.text(
                    "Spectating stopped because that target entered vanish.",
                    StaffMessageStyle.THEME_GOLD
            )));
            cancelTask.run();
        }
    }

    private boolean targetStillAvailable(TargetSnapshot snapshot) {
        Player target = plugin.getServer().getPlayer(snapshot.playerId());
        return !connectionChanged(snapshot, target)
                && !vanished.test(snapshot.playerId())
                && (!plugin.getServer().isOwnedByCurrentRegion(target) || targetEligible(target));
    }

    private boolean updateCamera(Player actor, TargetSnapshot snapshot) {
        CameraFollow camera = snapshot.camera();
        if (!canContinue(actor, camera)) {
            return false;
        }
        if (actor.getGameMode() != GameMode.SPECTATOR) {
            finishCamera(actor, camera);
            return false;
        }
        Entity current = actor.getSpectatorTarget();
        if (current != null && !sameConnection(camera.target, current)) {
            // Do not steal the camera back from a manually selected entity.
            finishCamera(actor, camera);
            return false;
        }
        try {
            if (!targetStillAvailable(snapshot)) {
                return endWithMessage(actor, camera, "Follow ended: the target left or became protected.");
            }
            boolean owned = plugin.getServer().isOwnedByCurrentRegion(camera.target);
            var result = camera.recovery.tick(actor, camera.target, owned, () -> locateRemoteTarget(snapshot));
            return switch (result) {
                case FIRST_ATTACHMENT -> {
                    actor.sendMessage(StaffMessageStyle.style(Component.text(
                            "Now spectating " + snapshot.name() + ". Sneak to stop following.", NamedTextColor.GREEN)));
                    yield true;
                }
                case ACTIVE -> true;
                case TIMED_OUT -> endWithMessage(actor, camera, "Follow ended: the camera could not reconnect in time.");
                case UNAVAILABLE -> endWithMessage(actor, camera, "Follow ended: the target or teleport is unavailable.");
            };
        } catch (RuntimeException failed) {
            return endWithMessage(actor, camera, "Follow ended: the camera could not reconnect safely.");
        }
    }

    private boolean endWithMessage(Player actor, CameraFollow camera, String text) {
        finishCamera(actor, camera);
        actor.sendMessage(StaffMessageStyle.style(Component.text(text, StaffMessageStyle.THEME_GOLD)));
        return false;
    }

    private CompletableFuture<Location> locateRemoteTarget(TargetSnapshot snapshot) {
        CompletableFuture<Location> result = new CompletableFuture<>();
        onEntity(snapshot.playerId(), live -> {
            if (connectionChanged(snapshot, live) || !targetEligible(live)) {
                result.complete(null);
                return;
            }
            result.complete(live.getLocation().clone());
        }, () -> result.complete(null));
        return result;
    }

    private static void detach(Player actor) {
        try {
            actor.setSpectatorTarget(null);
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Best effort: the actor may already have left spectator mode or retired.
        }
    }

    private void finishCamera(Player actor, CameraFollow camera) {
        if (forget(actor.getUniqueId(), camera)) {
            endCamera(actor, camera);
        }
    }

    private static void endCamera(Player actor, CameraFollow camera) {
        if (camera.previousMode == null || actor.getGameMode() != GameMode.SPECTATOR) {
            return;
        }
        Entity currentTarget = actor.getSpectatorTarget();
        if (currentTarget != null && !sameConnection(camera.target, currentTarget)) {
            return;
        }
        if (currentTarget != null) {
            detach(actor);
        }
        if (camera.previousMode != GameMode.SPECTATOR) {
            actor.setGameMode(camera.previousMode);
        }
    }

    void forget(UUID playerId) {
        follows.remove(playerId);
        cameraFollows.remove(playerId);
    }

    private boolean forget(UUID playerId, CameraFollow camera) {
        return camera != null && cameraFollows.remove(playerId, camera);
    }

    private void failure(UUID playerId, CameraFollow camera, String text) {
        if (camera == null || forget(playerId, camera)) {
            message(playerId, text);
        }
    }

    private boolean canContinue(Player actor, CameraFollow camera) {
        if (camera != null && (cameraFollows.get(actor.getUniqueId()) != camera
                || !sameConnection(camera.actor, actor))) {
            return false;
        }
        if (camera != null && actor.isSneaking()) {
            finishCamera(actor, camera);
            return false;
        }
        if (actorAuthorized.test(actor)) {
            return true;
        }
        finishCamera(actor, camera);
        actor.sendMessage(StaffMessageStyle.style(Component.text(
                "Follow/Spectate was cancelled because your staff session or permission changed.",
                StaffMessageStyle.THEME_CRIMSON
        )));
        return false;
    }

    private boolean targetEligible(Player target) {
        return StaffToolSpectateTargetPolicy.eligible(
                vanished.test(target.getUniqueId()),
                target.hasPermission(SPECTATE_EXEMPT_PERMISSION)
        );
    }

    private static boolean connectionChanged(TargetSnapshot snapshot, Player liveTarget) {
        return !sameConnection(snapshot.connection(), liveTarget);
    }

    // Bukkit entity equality is identity/UUID-oriented, but this guard must distinguish a reconnect
    // that reuses the same player UUID. Reference identity is intentional.
    @SuppressWarnings({"PMD.CompareObjectsWithEquals", "ReferenceEquality"})
    private static boolean sameConnection(Entity expected, Entity actual) {
        return expected == actual;
    }

    private void onEntity(UUID playerId, Consumer<Player> operation) {
        onEntity(playerId, operation, () -> {
        });
    }

    private void onEntity(UUID playerId, Consumer<Player> operation, Runnable retired) {
        AtomicBoolean settled = new AtomicBoolean();
        Runnable retireOnce = () -> {
            if (settled.compareAndSet(false, true)) {
                retired.run();
            }
        };
        try {
            plugin.getServer().getGlobalRegionScheduler().execute(
                    plugin,
                    () -> submitEntity(playerId, operation, retired, retireOnce, settled)
            );
        } catch (RuntimeException exception) {
            retireOnce.run();
        }
    }

    private void submitEntity(
            UUID playerId,
            Consumer<Player> operation,
            Runnable retired,
            Runnable retireOnce,
            AtomicBoolean settled
    ) {
        Player player = plugin.getServer().getPlayer(playerId);
        if (player == null) {
            retireOnce.run();
            return;
        }
        try {
            boolean scheduled = player.getScheduler().execute(
                    plugin,
                    () -> runOwned(player, operation, retired, settled),
                    retireOnce,
                    1L
            );
            if (!scheduled) {
                retireOnce.run();
            }
        } catch (RuntimeException exception) {
            retireOnce.run();
        }
    }

    private static void runOwned(
            Player player,
            Consumer<Player> operation,
            Runnable retired,
            AtomicBoolean settled
    ) {
        if (!settled.compareAndSet(false, true)) {
            return;
        }
        if (!player.isOnline()) {
            retired.run();
            return;
        }
        operation.accept(player);
    }

    private void message(UUID playerId, String text) {
        onEntity(playerId, player -> player.sendMessage(StaffMessageStyle.style(Component.text(text))));
    }

    private static final class CameraFollow {
        private final Player actor;
        private final Player target;
        private final StaffFollowCameraRecovery recovery = new StaffFollowCameraRecovery();
        private GameMode previousMode;

        private CameraFollow(Player actor, Player target) {
            this.actor = actor;
            this.target = target;
        }
    }

    private record TargetSnapshot(UUID playerId, String name, Location location, Player connection, CameraFollow camera) {
        private TargetSnapshot withLocation(Location currentLocation) {
            return new TargetSnapshot(playerId, name, currentLocation, connection, camera);
        }
    }
}
