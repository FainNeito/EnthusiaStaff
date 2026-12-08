package net.enthusia.staff.paper.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;
import net.enthusia.staff.domain.auth.StaffRank;
import org.bukkit.GameMode;
import org.junit.jupiter.api.Test;

class StaffModeFlightTest {
    @Test
    @SuppressWarnings("unchecked")
    void activeModeratorRegainsSurvivalFlightAndCanToggleSpectator() throws Exception {
        StaffModeRecoveryFixture fixture = new StaffModeRecoveryFixture();
        assertFalse(fixture.manager.toggleSpectator(fixture.player));
        fixture.moderator = true;
        fixture.activeSessions().put(StaffModeRecoveryFixture.PLAYER_ID, fixture.session(UUID.randomUUID()));
        fixture.field("ranks", Map.class).put(StaffModeRecoveryFixture.PLAYER_ID, StaffRank.MOD);
        fixture.manager.startRankReconciliation();
        fixture.rankTick.run();
        fixture.runEntityTasks();

        assertEquals(GameMode.SURVIVAL, fixture.gameMode);
        assertTrue(fixture.allowFlight);
        assertTrue(fixture.flying);
        fixture.flying = false;
        fixture.rankTick.run();
        fixture.runEntityTasks();
        assertFalse(fixture.flying, "staff can still land deliberately");

        fixture.entityTasks.addLast(() -> {
            assertTrue(fixture.manager.toggleSpectator(fixture.player));
            assertEquals(GameMode.SPECTATOR, fixture.gameMode);
            assertTrue(fixture.manager.toggleSpectator(fixture.player));
        });
        fixture.runEntityTasks();
        assertEquals(GameMode.SURVIVAL, fixture.gameMode);
        assertTrue(fixture.flying);
    }
}
