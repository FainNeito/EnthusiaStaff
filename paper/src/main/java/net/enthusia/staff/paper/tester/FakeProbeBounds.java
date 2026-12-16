package net.enthusia.staff.paper.tester;

import java.util.List;
import org.bukkit.Location;

/** World-space bounds of the displayed cells and the walkable footprint of a base. */
record FakeProbeBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    static FakeProbeBounds of(FakeBasePlacementPlanner.Anchor anchor, FakeBaseTemplate template) {
        List<FakeBaseTemplate.Cell> cells = template.cells();
        return new FakeProbeBounds(
                anchor.x() + cells.stream().mapToInt(FakeBaseTemplate.Cell::x).min().orElseThrow(),
                anchor.y() + (template.ore() == null ? 0 : template.minY()),
                anchor.z() + cells.stream().mapToInt(FakeBaseTemplate.Cell::z).min().orElseThrow(),
                anchor.x() + cells.stream().mapToInt(FakeBaseTemplate.Cell::x).max().orElseThrow() + 1,
                anchor.y() + template.maxY() + 1,
                anchor.z() + cells.stream().mapToInt(FakeBaseTemplate.Cell::z).max().orElseThrow() + 1);
    }

    boolean entered(Location from, Location to) {
        return !contains(from) && contains(to);
    }

    private boolean contains(Location where) {
        return where.getX() >= minX && where.getX() < maxX
                && where.getY() >= minY && where.getY() < maxY
                && where.getZ() >= minZ && where.getZ() < maxZ;
    }
}
