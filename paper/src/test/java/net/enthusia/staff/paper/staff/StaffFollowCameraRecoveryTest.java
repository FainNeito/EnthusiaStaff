package net.enthusia.staff.paper.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StaffFollowCameraRecoveryTest {
    private static StaffToolSpectateFlowHarness follow() {
        var harness = new StaffToolSpectateFlowHarness();
        harness.directFollow = true;
        harness.actor.gameMode = GameMode.SURVIVAL;
        return harness;
    }

    private static void tick(StaffToolSpectateFlowHarness harness, int count) {
        for (int i = 0; i < count && !harness.actor.recurring.isEmpty(); i++) {
            harness.actor.runRecurring();
        }
    }

    @Test
    void movingTargetOutsideTrackingRangeGetsOneFreshTeleportBeforeAttachment() {
        var harness = follow();
        harness.reachFinalTargetHandoff();
        harness.target.location.setX(180);
        harness.target.tracked = false;
        harness.runOwned(harness.target);
        harness.target.location.setX(187);
        harness.actor.teleport = new CompletableFuture<>();
        harness.runOwned(harness.actor);
        tick(harness, 12);
        assertEquals(2, harness.actor.teleports);
        assertEquals(187, harness.actor.lastDestination.getX());
        assertEquals(0, harness.actor.attachments);
        assertTrue(harness.actor.messages.isEmpty());

        harness.actor.teleport.complete(true);
        harness.target.location.setX(189);
        tick(harness, 5);
        assertEquals(2, harness.actor.teleports);
        assertNull(harness.actor.lastSpectator);
        harness.target.tracked = true;
        tick(harness, 6);
        assertSame(harness.target.player, harness.actor.lastSpectator);
        assertEquals(1, harness.actor.attachments);
        assertEquals(1, harness.actor.messages.size());
    }

    @Test
    void nearbyUntrackedTargetWaitsForClientWithoutRepeatedTeleports() {
        var harness = follow();
        harness.target.tracked = false;
        harness.finishSuccessfulFlow();
        tick(harness, 15);
        assertEquals(1, harness.actor.teleports);
        assertEquals(0, harness.actor.attachments);
        harness.target.tracked = true;
        tick(harness, 6);
        assertSame(harness.target.player, harness.actor.lastSpectator);
        assertEquals(1, harness.actor.attachments);
    }

    @Test
    void changingDimensionsWhileAttachedRejoinsTheSamePlayerAndKeepsOriginalMode() {
        var harness = follow();
        harness.finishSuccessfulFlow();
        assertDimensionChangeRecovery(harness, 2);
        assertDimensionChangeRecovery(harness, 3);
        assertTrue(harness.flow.stop(harness.actor.player));
        assertEquals(GameMode.SURVIVAL, harness.actor.gameMode);
        assertNull(harness.actor.lastSpectator);
    }

    private static void assertDimensionChangeRecovery(StaffToolSpectateFlowHarness harness, int expectedCount) {
        harness.actor.observeClientCamera(null);
        harness.target.location = new Location(harness.world(), 42, 72, -14);
        harness.target.tracked = false;
        harness.actor.teleport = new CompletableFuture<>();
        tick(harness, 10);
        assertSame(harness.target.location.getWorld(), harness.actor.lastDestination.getWorld());
        assertEquals(expectedCount, harness.actor.teleports);
        harness.actor.teleport.complete(true);
        harness.target.tracked = true;
        tick(harness, 23);
        assertSame(harness.target.player, harness.actor.lastSpectator);
        assertEquals(expectedCount, harness.actor.attachments);
        assertEquals(1, harness.actor.messages.size(), "Silent recovery, one initial success");
        assertEquals(1, harness.actor.recurring.size());
    }

    @Test
    void worldResetResendsCameraEvenIfServerRetainedTheSpectatorReference() {
        var harness = follow();
        harness.finishSuccessfulFlow();
        harness.target.location = new Location(harness.world(), 12, 80, -2);
        harness.actor.location = harness.target.location.clone();
        tick(harness, 6);
        assertSame(harness.target.player, harness.actor.lastSpectator);
        assertEquals(2, harness.actor.attachments);
        assertEquals(1, harness.actor.teleports);
        assertEquals(1, harness.actor.messages.size());
    }

    @Test
    void transientCameraLossAndAnUnconfirmedFirstAttachmentRecoverWithoutAnotherCommand() {
        var harness = follow();
        harness.actor.acceptCamera = false;
        harness.finishSuccessfulFlow();
        assertTrue(harness.actor.messages.isEmpty());
        harness.actor.acceptCamera = true;
        tick(harness, 7);
        assertSame(harness.target.player, harness.actor.lastSpectator);
        harness.actor.lastSpectator = null;
        tick(harness, 7);
        assertSame(harness.target.player, harness.actor.lastSpectator);
        assertEquals(1, harness.actor.messages.size());
        assertEquals(1, harness.actor.teleports);
    }

    @Test
    void lossOfTrackingWhileServerStillShowsTheCameraRequiresAFreshAttach() {
        var harness = follow();
        harness.finishSuccessfulFlow();
        harness.target.tracked = false;
        tick(harness, 4);
        assertNull(harness.actor.lastSpectator);
        harness.target.tracked = true;
        tick(harness, 6);
        assertSame(harness.target.player, harness.actor.lastSpectator);
        assertEquals(2, harness.actor.attachments);
        assertEquals(1, harness.actor.messages.size());
    }

    @Test
    void deliberateSwitchOfCameraOrGameModeIsNeverUndone() {
        var harness = follow();
        harness.finishSuccessfulFlow();
        var thirdPlayer = harness.new Handle(java.util.UUID.randomUUID(), "Other", false);
        harness.actor.lastSpectator = thirdPlayer.player;
        tick(harness, 8);
        assertFalse(harness.flow.stop(harness.actor.player));
        assertSame(thirdPlayer.player, harness.actor.lastSpectator);
        assertEquals(GameMode.SPECTATOR, harness.actor.gameMode);
        assertEquals(1, harness.actor.attachments);

        harness = follow();
        harness.finishSuccessfulFlow();
        harness.actor.lastSpectator = null;
        harness.actor.gameMode = GameMode.CREATIVE;
        tick(harness, 8);
        assertEquals(GameMode.CREATIVE, harness.actor.gameMode);
        assertEquals(1, harness.actor.attachments);
        assertFalse(harness.flow.stop(harness.actor.player));
    }

    @Test
    void targetExemptionOrReconnectEndsTheCameraAndRestoresMode() {
        for (boolean reconnect : new boolean[]{false, true}) {
            var harness = follow();
            harness.finishSuccessfulFlow();
            if (reconnect) {
                harness.reconnectTarget();
            } else {
                harness.target.exempt.set(true);
            }
            tick(harness, 6);
            assertNull(harness.actor.lastSpectator);
            assertEquals(GameMode.SURVIVAL, harness.actor.gameMode);
            assertEquals(1, harness.actor.attachments);
            assertFalse(harness.flow.stop(harness.actor.player));
        }
    }

    @Test
    void crossRegionRecoveryUsesOneTargetProbeAndRejectsStaleAuthority() {
        var harness = follow();
        harness.finishSuccessfulFlow();
        harness.actor.lastSpectator = null;
        harness.ownsTarget = false;
        harness.target.location = new Location(harness.world(), 4, 70, 30);
        tick(harness, 10);
        assertEquals(1, harness.globalTasks.size());
        harness.runOwned(harness.target);
        harness.actor.permission.set(false);
        tick(harness, 12);
        assertEquals(1, harness.actor.teleports);
        assertEquals(1, harness.actor.attachments);
        assertNull(harness.actor.lastSpectator);
        assertEquals(GameMode.SURVIVAL, harness.actor.gameMode);
        assertFalse(harness.flow.stop(harness.actor.player));
    }

    @Test
    void crossRegionProbeCannotOverrideNewerOwnedPosition() {
        var harness = follow();
        harness.finishSuccessfulFlow();
        harness.actor.lastSpectator = null;
        harness.ownsTarget = false;
        harness.target.location = new Location(harness.world(), 48, 70, 30);
        tick(harness, 8);
        harness.runOwned(harness.target);
        harness.ownsTarget = true;
        harness.target.location = harness.actor.location.clone();
        tick(harness, 10);
        assertSame(harness.target.player, harness.actor.lastSpectator);
        assertEquals(1, harness.actor.teleports);
        assertTrue(harness.globalTasks.isEmpty());
    }

    @Test
    void remoteProbeRequiresLivePermissionAndTrackingBeforeItCanReattach() {
        var harness = follow();
        harness.finishSuccessfulFlow();
        harness.ownsTarget = false;
        harness.target.location = new Location(harness.world(), 48, 70, 30);
        tick(harness, 10);
        harness.runOwned(harness.target);
        harness.actor.teleport = new CompletableFuture<>();
        tick(harness, 10);
        assertEquals(2, harness.actor.teleports);
        assertNull(harness.actor.lastSpectator);
        harness.actor.teleport.complete(true);
        harness.ownsTarget = true;
        harness.target.exempt.set(true);
        tick(harness, 10);
        assertEquals(1, harness.actor.attachments);
        assertEquals(GameMode.SURVIVAL, harness.actor.gameMode);
        assertFalse(harness.flow.stop(harness.actor.player));
    }

    @Test
    void aQuickSneakDuringRecoveryFencesTheLateTeleportAndLeavesANewerModeAlone() {
        var harness = follow();
        harness.finishSuccessfulFlow();
        harness.actor.teleport = new CompletableFuture<>();
        harness.target.location = new Location(harness.world(), 48, 70, 30);
        tick(harness, 8);
        assertEquals(2, harness.actor.teleports);
        assertTrue(harness.flow.stopCamera(harness.actor.player));
        assertEquals(GameMode.SURVIVAL, harness.actor.gameMode);
        harness.actor.gameMode = GameMode.CREATIVE;
        harness.actor.teleport.complete(true);
        tick(harness, 6);
        assertEquals(GameMode.CREATIVE, harness.actor.gameMode);
        assertNull(harness.actor.lastSpectator);
        assertEquals(1, harness.actor.attachments);
        assertTrue(harness.actor.recurring.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void teleportFailureAndStalledFutureBothRestoreTheOriginalModeWithoutRetrying(boolean stalled) {
        var harness = follow();
        harness.finishSuccessfulFlow();
        harness.actor.teleport = new CompletableFuture<>();
        harness.target.location = new Location(harness.world(), 48, 70, 30);
        tick(harness, 10);
        assertEquals(2, harness.actor.teleports);
        if (!stalled) {
            harness.actor.teleport.complete(false);
        }
        tick(harness, 130);
        assertEquals(2, harness.actor.teleports);
        assertNull(harness.actor.lastSpectator);
        assertEquals(GameMode.SURVIVAL, harness.actor.gameMode);
        assertFalse(harness.flow.stop(harness.actor.player));
        assertTrue(harness.actor.recurring.isEmpty());
    }

    @Test
    void remoteProbeCannotFollowAReconnectedOrVanishedTarget() {
        for (boolean reconnect : new boolean[]{false, true}) {
            var harness = follow();
            harness.finishSuccessfulFlow();
            harness.ownsTarget = false;
            harness.target.location = new Location(harness.world(), 48, 70, 30);
            tick(harness, 10);
            harness.runOwned(harness.target);
            if (reconnect) {
                harness.reconnectTarget();
            } else {
                harness.vanished.add(harness.targetId);
            }
            tick(harness, 8);
            assertEquals(1, harness.actor.teleports);
            assertEquals(1, harness.actor.attachments);
            assertEquals(GameMode.SURVIVAL, harness.actor.gameMode);
            assertFalse(harness.flow.stop(harness.actor.player));
        }
    }

    @Test
    void neverTrackingOrRepeatedlyLosingCameraTimesOutAndRestoresMode() {
        for (boolean tracked : new boolean[]{false, true}) {
            var harness = follow();
            harness.target.tracked = tracked;
            harness.finishSuccessfulFlow();
            for (int i = 0; i < 200 && !harness.actor.recurring.isEmpty(); i++) {
                harness.actor.lastSpectator = null;
                harness.actor.runRecurring();
            }
            assertTrue(harness.actor.recurring.isEmpty());
            assertNull(harness.actor.lastSpectator);
            assertEquals(GameMode.SURVIVAL, harness.actor.gameMode);
            assertTrue(harness.actor.attachments <= 25);
            assertEquals(1, harness.actor.teleports);
            assertFalse(harness.flow.stop(harness.actor.player));
        }
    }
}
