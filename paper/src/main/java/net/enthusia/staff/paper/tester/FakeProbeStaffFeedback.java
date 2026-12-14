package net.enthusia.staff.paper.tester;

import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.paper.auth.PaperStaffRankResolver;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.entity.Player;

/** Private client particles and chat. No marker entity or real block is added to the world. */
final class FakeProbeStaffFeedback {
    static final String VISIT_COMMAND = "staffprobe";
    private static final Particle.DustOptions DUST = new Particle.DustOptions(Color.fromRGB(255, 167, 66), 1.25F);

    private FakeProbeStaffFeedback() {
    }

    static boolean isModerator(Player player) {
        return PaperStaffRankResolver.resolve(player::hasPermission)
                .filter(FakeProbeStaffFeedback::receivesAlerts).isPresent();
    }

    static boolean receivesAlerts(StaffRank rank) {
        return rank != null && rank.atLeast(StaffRank.MOD);
    }

    static Component alert(FakeBaseOperation probe, String description) {
        return StaffMessageStyle.style(Component.text(
                probe.targetName + " " + description + " · " + probe.template.label() + " ", StaffMessageStyle.THEME_GOLD)
                .append(Component.text("[Teleport in Staff Mode]", StaffMessageStyle.THEME_COPPER)
                        .clickEvent(ClickEvent.runCommand("/enthusiastaff:" + VISIT_COMMAND + " " + probe.operationId))));
    }

    static void outline(Player viewer, FakeBaseOperation probe) {
        drawBox(viewer, probe.bounds);
        if (probe.template.ore() != null) {
            // Give staff an above-vein reference even when the terrain hides the buried outline.
            var a = probe.anchor;
            drawBox(viewer, new FakeProbeBounds(a.x(), a.y(), a.z(), a.x() + 1, a.y() + 1, a.z() + 1));
        }
    }

    private static void drawBox(Player viewer, FakeProbeBounds b) {
        int[] xFaces = {b.minX(), b.maxX()};
        int[] yFaces = {b.minY(), b.maxY()};
        int[] zFaces = {b.minZ(), b.maxZ()};
        for (int x : xFaces) {
            for (int y : yFaces) {
                for (int z : zFaces) {
                    dot(viewer, x, y, z);
                }
                for (int z = b.minZ() + 1; z < b.maxZ(); z++) {
                    dot(viewer, x, y, z);
                }
            }
            for (int y = b.minY() + 1; y < b.maxY(); y++) {
                dot(viewer, x, y, b.minZ());
                dot(viewer, x, y, b.maxZ());
            }
        }
        for (int x = b.minX() + 1; x < b.maxX(); x++) {
            dot(viewer, x, b.minY(), b.minZ());
            dot(viewer, x, b.minY(), b.maxZ());
            dot(viewer, x, b.maxY(), b.minZ());
            dot(viewer, x, b.maxY(), b.maxZ());
        }
    }

    private static void dot(Player viewer, int x, int y, int z) {
        viewer.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, DUST);
    }
}
