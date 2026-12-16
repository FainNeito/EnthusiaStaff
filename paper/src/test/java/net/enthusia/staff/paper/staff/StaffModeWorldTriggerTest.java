package net.enthusia.staff.paper.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockReceiveGameEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.junit.jupiter.api.Test;

class StaffModeWorldTriggerTest {
    @Test
    void physicalTriggersAreBlockedForActiveStaffIncludingUnrestrictedStaff() throws Exception {
        StaffModeRecoveryFixture fixture = new StaffModeRecoveryFixture();
        fixture.unrestricted = true;
        fixture.startExit();
        StaffModeWorldInteractionListener listener = new StaffModeWorldInteractionListener(fixture.manager);
        for (Material material : List.of(Material.OAK_PRESSURE_PLATE, Material.STONE_PRESSURE_PLATE,
                Material.LIGHT_WEIGHTED_PRESSURE_PLATE, Material.HEAVY_WEIGHTED_PRESSURE_PLATE,
                Material.TRIPWIRE, Material.SCULK_SHRIEKER)) {
            assertBlockedInteraction(listener, fixture.player, Action.PHYSICAL, material);
        }

        for (Material material : List.of(Material.LEVER, Material.OAK_BUTTON, Material.STONE_BUTTON)) {
            assertBlockedInteraction(listener, fixture.player, Action.RIGHT_CLICK_BLOCK, material);
        }

        PlayerInteractEvent door = new PlayerInteractEvent(fixture.player, Action.RIGHT_CLICK_BLOCK, null,
                block(Material.OAK_DOOR), BlockFace.UP);
        listener.onInteract(door);
        assertNotEquals(Event.Result.DENY, door.useInteractedBlock());

        fixture.activeSessions().clear();
        PlayerInteractEvent ordinary = new PlayerInteractEvent(fixture.player, Action.PHYSICAL, null,
                block(Material.STONE_PRESSURE_PLATE), BlockFace.UP);
        listener.onInteract(ordinary);
        assertNotEquals(Event.Result.DENY, ordinary.useInteractedBlock());
    }

    @Test
    void sculkVibrationsAndProjectileTriggersAreScopedToActiveStaff() throws Exception {
        StaffModeRecoveryFixture fixture = new StaffModeRecoveryFixture();
        fixture.startExit();
        StaffModeWorldInteractionListener listener = new StaffModeWorldInteractionListener(fixture.manager);
        Entity arrow = (Entity) Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
                new Class<?>[]{Projectile.class}, (instance, method, args) -> {
                    if (method.getName().equals("getShooter")) {
                        return fixture.player;
                    }
                    throw new AssertionError(method);
                });
        for (Material material : List.of(Material.SCULK_SENSOR, Material.CALIBRATED_SCULK_SENSOR,
                Material.SCULK_SHRIEKER)) {
            for (Entity source : List.of(fixture.player, arrow)) {
                assertBlockedVibration(listener, material, source);
            }
        }
        BlockReceiveGameEvent ambient = new BlockReceiveGameEvent(null, block(Material.SCULK_SENSOR), null);
        listener.onSculkVibration(ambient);
        assertFalse(ambient.isCancelled());
        BlockReceiveGameEvent unrelated = new BlockReceiveGameEvent(null, block(Material.STONE), fixture.player);
        listener.onSculkVibration(unrelated);
        assertFalse(unrelated.isCancelled());

        EntityInteractEvent tripwire = new EntityInteractEvent(arrow, block(Material.TRIPWIRE));
        listener.onProjectileTrigger(tripwire);
        assertTrue(tripwire.isCancelled());

        fixture.activeSessions().clear();
        BlockReceiveGameEvent ordinary = new BlockReceiveGameEvent(null, block(Material.SCULK_SENSOR), fixture.player);
        listener.onSculkVibration(ordinary);
        assertFalse(ordinary.isCancelled());
        EntityInteractEvent ordinaryArrow = new EntityInteractEvent(arrow, block(Material.OAK_BUTTON));
        listener.onProjectileTrigger(ordinaryArrow);
        assertFalse(ordinaryArrow.isCancelled());
    }

    private static void assertBlockedInteraction(StaffModeWorldInteractionListener listener,
            org.bukkit.entity.Player player, Action action, Material material) {
        PlayerInteractEvent event = new PlayerInteractEvent(player, action, null, block(material), BlockFace.UP);
        listener.onInteract(event);
        assertEquals(Event.Result.DENY, event.useInteractedBlock(), material.name());
    }

    private static void assertBlockedVibration(StaffModeWorldInteractionListener listener,
            Material material, Entity source) {
        BlockReceiveGameEvent event = new BlockReceiveGameEvent(null, block(material), source);
        listener.onSculkVibration(event);
        assertTrue(event.isCancelled(), material.name());
    }

    private static Block block(Material material) {
        return (Block) Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[]{Block.class},
                (instance, method, args) -> {
                    if (method.getName().equals("getType")) {
                        return material;
                    }
                    throw new AssertionError(method);
                });
    }
}
