package net.enthusia.staff.paper.staff;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityExhaustionEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;

/** Prevents hunger drain only while the Staff Mode profile is active. */
public final class StaffModeHungerProtection implements Listener {
    private final Predicate<UUID> active;

    public StaffModeHungerProtection(StaffModeManager staffMode) {
        this(Objects.requireNonNull(staffMode, "staffMode")::active);
    }

    StaffModeHungerProtection(Predicate<UUID> active) {
        this.active = Objects.requireNonNull(active, "active");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExhaustion(EntityExhaustionEvent event) {
        // Exhaustion can drain saturation even before any food-level change is emitted.
        if (event.getEntity() instanceof Player player
                && event.getExhaustion() > 0 && active.test(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player
                && event.getFoodLevel() < player.getFoodLevel() && active.test(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }
}
