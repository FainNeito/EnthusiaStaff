package net.enthusia.staff.paper.tester;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.enthusia.staff.paper.staff.StaffModeManager;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Runs the normal Staff Mode entry before visiting a probe from a staff chat link. */
final class FakeProbeVisit {
    private static final int ENTRY_CHECKS = 100;
    private static final long ENTRY_POLL_TICKS = 2L;
    private static final int[] NEARBY_OFFSETS = {0, 1, -1, 2, -2};
    private static final String STAFF_MODE_PERMISSION = "enthusiastaff.staffmode";
    private final JavaPlugin plugin;
    private final StaffModeManager staffMode;
    private final Predicate<FakeBaseOperation> available;
    private final BiConsumer<UUID, FakeBaseOperation> recordVisit;
    private final Set<UUID> pending = ConcurrentHashMap.newKeySet();

    FakeProbeVisit(JavaPlugin plugin, StaffModeManager staffMode, Predicate<FakeBaseOperation> available,
            BiConsumer<UUID, FakeBaseOperation> recordVisit) {
        this.plugin = plugin;
        this.staffMode = staffMode;
        this.available = available;
        this.recordVisit = recordVisit;
    }

    static boolean canVisit(Player staff) {
        return FakeProbeStaffFeedback.isModerator(staff) && staff.hasPermission(STAFF_MODE_PERMISSION);
    }

    void visit(Player staff, FakeBaseOperation probe) {
        UUID staffId = staff.getUniqueId();
        if (!canVisit(staff)) {
            tell(staff, "Only authorized moderation staff can visit a probe.");
            return;
        }
        if (probe == null || !available.test(probe) || probe.targetId.equals(staffId)) {
            tell(staff, "This probe is no longer available.");
            return;
        }
        if (!pending.add(staffId)) {
            tell(staff, "A probe visit is already in progress.");
            return;
        }
        if (staffMode.authorityActive(staffId)) {
            locateLanding(staff, probe);
            return;
        }
        startEntry(staff, probe);
    }

    private void startEntry(Player staff, FakeBaseOperation probe) {
        UUID staffId = staff.getUniqueId();
        var command = plugin.getCommand("staff");
        if (command == null) {
            cancel(staff, "Staff Mode is unavailable. Teleport cancelled.");
            return;
        }
        try {
            if (!staffMode.active(staffId) && !staffMode.transitioning(staffId)) {
                command.execute(staff, "staff", new String[0]);
            }
            AtomicInteger checks = new AtomicInteger(ENTRY_CHECKS);
            var check = staff.getScheduler().runAtFixedRate(plugin,
                    task -> checkEntry(staff, probe, task, checks.decrementAndGet()), () -> pending.remove(staffId),
                    ENTRY_POLL_TICKS, ENTRY_POLL_TICKS);
            if (check == null) {
                cancel(staff, "Staff Mode confirmation could not start. Teleport cancelled.");
            }
        } catch (RuntimeException failure) {
            cancel(staff, "Staff Mode confirmation could not start. Teleport cancelled.");
        }
    }

    private void checkEntry(Player staff, FakeBaseOperation probe, ScheduledTask task, int checksRemaining) {
        if (!available.test(probe) || !canVisit(staff)) {
            task.cancel();
            cancel(staff, "This probe is no longer available.");
        } else if (staffMode.authorityActive(staff.getUniqueId())) {
            task.cancel();
            locateLanding(staff, probe);
        } else if (checksRemaining <= 0) {
            task.cancel();
            cancel(staff, "Staff Mode did not activate. Teleport cancelled.");
        }
    }

    private void locateLanding(Player staff, FakeBaseOperation probe) {
        World world = plugin.getServer().getWorld(probe.worldId);
        if (world == null) {
            cancel(staff, "The probe location is no longer available.");
            return;
        }
        try {
            plugin.getServer().getRegionScheduler().execute(plugin, world, probe.anchor.chunkX(),
                    probe.anchor.chunkZ(), () -> findLandingOnRegion(staff, probe, world));
        } catch (RuntimeException failure) {
            cancel(staff, "The probe location is no longer available.");
        }
    }

    private void findLandingOnRegion(Player staff, FakeBaseOperation probe, World world) {
        Location landing = null;
        try {
            if (available.test(probe)) {
                landing = safeLanding(world, probe.anchor);
            }
        } catch (RuntimeException failure) {
            plugin.getLogger().log(java.util.logging.Level.FINE, "Could not inspect probe landing", failure);
        }
        handOffLanding(staff, probe, landing);
    }

    private void handOffLanding(Player staff, FakeBaseOperation probe, Location landing) {
        UUID staffId = staff.getUniqueId();
        try {
            boolean scheduled = staff.getScheduler().execute(plugin, () -> teleport(staff, probe, landing),
                    () -> pending.remove(staffId), 1L);
            if (!scheduled) {
                pending.remove(staffId);
            }
        } catch (RuntimeException failure) {
            pending.remove(staffId);
        }
    }

    private void teleport(Player staff, FakeBaseOperation probe, Location landing) {
        UUID staffId = staff.getUniqueId();
        if (landing == null || !staffMode.authorityActive(staffId) || !canVisit(staff) || !available.test(probe)) {
            cancel(staff, "A safe probe visit is no longer available.");
            return;
        }
        try {
            staff.teleportAsync(landing).whenComplete((moved, failure) -> {
                pending.remove(staffId);
                if (failure == null && Boolean.TRUE.equals(moved)) {
                    recordVisit.accept(staffId, probe);
                } else {
                    staff.getScheduler().execute(plugin, () -> tell(staff, "Could not teleport to the probe."), null, 1L);
                }
            });
        } catch (RuntimeException failure) {
            cancel(staff, "Could not teleport to the probe.");
        }
    }

    private static Location safeLanding(World world, FakeBasePlacementPlanner.Anchor anchor) {
        var blocks = new FakeBaseWorldBlockView(world);
        if (!blocks.isChunkLoaded(anchor.chunkX(), anchor.chunkZ())) {
            return null;
        }
        for (int dy : NEARBY_OFFSETS) {
            int y = anchor.y() + dy;
            if (y - 1 < blocks.minHeight() || y + 1 >= blocks.maxHeight()) {
                continue;
            }
            Location landing = findLandingAtHeight(world, blocks, anchor, y);
            if (landing != null) {
                return landing;
            }
        }
        return null;
    }

    private static Location findLandingAtHeight(World world, FakeBasePlacementPlanner.BlockView blocks,
            FakeBasePlacementPlanner.Anchor anchor, int y) {
        for (int dx : NEARBY_OFFSETS) {
            for (int dz : NEARBY_OFFSETS) {
                int x = anchor.x() + dx;
                int z = anchor.z() + dz;
                if (safeColumn(blocks, anchor, x, y, z)) {
                    return new Location(world, x + 0.5, y, z + 0.5);
                }
            }
        }
        return null;
    }

    private static boolean safeColumn(FakeBasePlacementPlanner.BlockView blocks,
            FakeBasePlacementPlanner.Anchor anchor, int x, int y, int z) {
        return (x >> 4) == anchor.chunkX() && (z >> 4) == anchor.chunkZ()
                && blocks.isAir(x, y, z) && blocks.isAir(x, y + 1, z)
                && blocks.isSafeFloor(x, y - 1, z);
    }

    private void cancel(Player staff, String message) {
        pending.remove(staff.getUniqueId());
        tell(staff, message);
    }

    private static void tell(Player staff, String message) {
        staff.sendMessage(StaffMessageStyle.warning(message));
    }
}
