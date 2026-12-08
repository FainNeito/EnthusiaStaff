package net.enthusia.staff.paper.tester;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import org.bukkit.Material;

/** Finds a conflict-free placement without loading chunks or mutating real blocks. */
final class FakeBasePlacementPlanner {
    private static final int INTERIOR_FLOOR_RADIUS = 2;
    private static final int[] HORIZONTAL_OFFSETS = {0, 4, -4};
    private static final int[] VERTICAL_OFFSETS = {0, 1, -1, 2, -2};

    Optional<Anchor> find(
            int targetX, int targetY, int targetZ,
            BlockView blocks, FakeBaseTemplate template
    ) {
        int chunkX = targetX >> 4;
        int chunkZ = targetZ >> 4;
        if (!blocks.isChunkLoaded(chunkX, chunkZ)) {
            return Optional.empty();
        }
        Set<Anchor> candidates = candidates(targetX, targetY, targetZ, chunkX, chunkZ, placementRadius(template));
        for (Anchor candidate : candidates) {
            if (safe(candidate, blocks, template) && avoidsPlayer(candidate, template, targetX, targetY, targetZ)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    boolean safe(Anchor anchor, BlockView blocks, FakeBaseTemplate template) {
        if (!blocks.isChunkLoaded(anchor.chunkX(), anchor.chunkZ())
                || !insideWorldHeight(anchor, blocks, template)) {
            return false;
        }
        if (template.ore() != null) {
            return oreCellsAreBuried(anchor, blocks, template);
        }
        return templateCellsAreClear(anchor, blocks, template)
                && interiorIsClear(anchor, blocks)
                && interiorFloorIsSafe(anchor, blocks);
    }

    static boolean avoidsPlayer(Anchor anchor, FakeBaseTemplate template, int targetX, int targetY, int targetZ) {
        int relativeX = targetX - anchor.x();
        int relativeY = targetY - anchor.y();
        int relativeZ = targetZ - anchor.z();
        return template.cells().stream().noneMatch(cell -> cell.x() == relativeX && cell.z() == relativeZ
                && cell.y() >= relativeY && cell.y() <= relativeY + 2);
    }

    private static int placementRadius(FakeBaseTemplate template) {
        return template.ore() == null
                ? Math.max(template.radius(), INTERIOR_FLOOR_RADIUS) : template.radius() + 1;
    }

    private static boolean insideWorldHeight(Anchor anchor, BlockView blocks, FakeBaseTemplate template) {
        int minOffset = Math.min(-1, template.minY() - 1);
        int maxOffset = Math.max(FakeBaseTemplate.HEIGHT, template.maxY());
        return anchor.y() + minOffset >= blocks.minHeight() && anchor.y() + maxOffset < blocks.maxHeight();
    }

    private static boolean oreCellsAreBuried(Anchor anchor, BlockView blocks, FakeBaseTemplate template) {
        for (FakeBaseTemplate.Cell cell : template.cells()) {
            int x = anchor.x() + cell.x();
            int y = anchor.y() + cell.y();
            int z = anchor.z() + cell.z();
            if (!inAnchorChunk(anchor, x - 1, z - 1) || !inAnchorChunk(anchor, x + 1, z + 1)
                    || !isOreHost(blocks.oreHost(x, y, z))
                    || !enclosed(blocks, x, y, z)) {
                return false;
            }
        }
        return true;
    }

    private static boolean enclosed(BlockView blocks, int x, int y, int z) {
        return blocks.occludes(x, y - 1, z) && blocks.occludes(x, y + 1, z)
                && blocks.occludes(x - 1, y, z) && blocks.occludes(x + 1, y, z)
                && blocks.occludes(x, y, z - 1) && blocks.occludes(x, y, z + 1);
    }

    private static boolean isOreHost(Material material) {
        return material == Material.STONE || material == Material.DEEPSLATE;
    }

    private static boolean templateCellsAreClear(
            Anchor anchor, BlockView blocks, FakeBaseTemplate template
    ) {
        for (FakeBaseTemplate.Cell cell : template.cells()) {
            int x = anchor.x() + cell.x();
            int y = anchor.y() + cell.y();
            int z = anchor.z() + cell.z();
            if (!inAnchorChunk(anchor, x, z) || !blocks.isAir(x, y, z)) {
                return false;
            }
        }
        return true;
    }

    private static boolean interiorIsClear(Anchor anchor, BlockView blocks) {
        for (int y = 0; y < FakeBaseTemplate.HEIGHT; y++) {
            for (int x = -INTERIOR_FLOOR_RADIUS; x <= INTERIOR_FLOOR_RADIUS; x++) {
                for (int z = -INTERIOR_FLOOR_RADIUS; z <= INTERIOR_FLOOR_RADIUS; z++) {
                    if (!blocks.isAir(anchor.x() + x, anchor.y() + y, anchor.z() + z)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean inAnchorChunk(Anchor anchor, int x, int z) {
        return (x >> 4) == anchor.chunkX() && (z >> 4) == anchor.chunkZ();
    }

    private static boolean interiorFloorIsSafe(Anchor anchor, BlockView blocks) {
        for (int x = -INTERIOR_FLOOR_RADIUS; x <= INTERIOR_FLOOR_RADIUS; x++) {
            for (int z = -INTERIOR_FLOOR_RADIUS; z <= INTERIOR_FLOOR_RADIUS; z++) {
                if (!blocks.isSafeFloor(anchor.x() + x, anchor.y() - 1, anchor.z() + z)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static Set<Anchor> candidates(
            int targetX, int targetY, int targetZ, int chunkX, int chunkZ, int radius
    ) {
        int minX = (chunkX << 4) + radius;
        int maxX = (chunkX << 4) + 15 - radius;
        int minZ = (chunkZ << 4) + radius;
        int maxZ = (chunkZ << 4) + 15 - radius;
        int centerX = clamp(targetX, minX, maxX);
        int centerZ = clamp(targetZ, minZ, maxZ);
        Set<Anchor> candidates = new LinkedHashSet<>();
        for (int yOffset : VERTICAL_OFFSETS) {
            for (int xOffset : HORIZONTAL_OFFSETS) {
                for (int zOffset : HORIZONTAL_OFFSETS) {
                    candidates.add(new Anchor(
                            clamp(centerX + xOffset, minX, maxX),
                            targetY + yOffset,
                            clamp(centerZ + zOffset, minZ, maxZ)
                    ));
                }
            }
        }
        return candidates;
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    interface BlockView {
        int minHeight();

        int maxHeight();

        boolean isChunkLoaded(int chunkX, int chunkZ);

        boolean isAir(int x, int y, int z);

        boolean isSafeFloor(int x, int y, int z);

        default boolean occludes(int x, int y, int z) {
            return isSafeFloor(x, y, z);
        }

        default Material oreHost(int x, int y, int z) {
            return Material.AIR;
        }
    }

    record Anchor(int x, int y, int z) {
        int chunkX() {
            return x >> 4;
        }

        int chunkZ() {
            return z >> 4;
        }
    }
}
