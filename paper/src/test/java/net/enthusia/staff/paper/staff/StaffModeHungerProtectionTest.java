package net.enthusia.staff.paper.staff;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityExhaustionEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.junit.jupiter.api.Test;

class StaffModeHungerProtectionTest {
    private final UUID id = UUID.randomUUID();
    private final AtomicBoolean onDuty = new AtomicBoolean();
    private final StaffModeHungerProtection listener =
            new StaffModeHungerProtection(playerId -> id.equals(playerId) && onDuty.get());
    private final Player staff = player(id);
    private final Player regular = player(UUID.randomUUID());

    @Test
    void blocksExhaustionAndFoodLossForActiveStaffOnly() {
        onDuty.set(true);

        assertTrue(exhaustion(staff).isCancelled());
        assertTrue(food(staff, 13).isCancelled());
        assertFalse(exhaustion(regular).isCancelled());
        assertFalse(food(regular, 13).isCancelled());
    }

    @Test
    void preservesFoodGainsAndAllowsNormalSurvivalAfterStaffModeEnds() {
        onDuty.set(true);
        assertFalse(food(staff, 18).isCancelled());
        assertFalse(food(staff, 14).isCancelled());
        assertTrue(food(staff, 13).isCancelled());

        onDuty.set(false);
        assertFalse(exhaustion(staff).isCancelled());
        assertFalse(food(staff, 13).isCancelled());
    }

    private EntityExhaustionEvent exhaustion(Player player) {
        var event = new EntityExhaustionEvent(player, EntityExhaustionEvent.ExhaustionReason.SPRINT, 0.1f);
        listener.onExhaustion(event);
        return event;
    }

    private FoodLevelChangeEvent food(Player player, int level) {
        var event = new FoodLevelChangeEvent(player, level, null);
        listener.onFoodLevelChange(event);
        return event;
    }

    private static Player player(UUID id) {
        return (Player) Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "getFoodLevel" -> 14;
                    default -> throw new AssertionError("Unexpected player call: " + method.getName());
                });
    }
}
