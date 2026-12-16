package net.enthusia.staff.paper.tester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class FakeOrePlacementTest {
    private final FakeBasePlacementPlanner planner = new FakeBasePlacementPlanner();

    @Test
    void placesABuriedVeinInLoadedDeepslateAndPreservesOreVariant() {
        var template = FakeBaseTemplate.ore(FakeOreKind.DIAMOND);
        var blocks = new Terrain(Material.DEEPSLATE);
        var anchor = planner.find(15, -20, 15, blocks, template).orElseThrow();
        assertEquals(0, anchor.chunkX());
        assertEquals(0, anchor.chunkZ());
        assertTrue(template.cells().stream().allMatch(cell -> cell.y() <= -3));
        assertEquals(Material.DEEPSLATE_DIAMOND_ORE, template.ore().forHost(Material.DEEPSLATE));
    }

    @Test
    void doesNotOverlayExistingOreOrAnExposedCave() {
        var template = FakeBaseTemplate.ore(FakeOreKind.DIAMOND);
        assertTrue(planner.find(8, -20, 8, new Terrain(Material.DIAMOND_ORE), template).isEmpty());
        assertFalse(planner.safe(new FakeBasePlacementPlanner.Anchor(8, -20, 8),
                new Terrain(Material.DEEPSLATE), template));
    }

    @Test
    void ancientDebrisIsBuriedInNetherrackAndNeverOverlaysExistingDebris() {
        var template = FakeBaseTemplate.ore(FakeOreKind.parse("ancient-debris"));
        assertEquals(Material.ANCIENT_DEBRIS, template.ore().forHost(Material.NETHERRACK));
        assertEquals(2, template.cells().size());
        assertTrue(planner.find(8, -20, 8, new Terrain(Material.NETHERRACK), template).isPresent());
        assertTrue(planner.find(8, -20, 8, new Terrain(Material.STONE), template).isEmpty());
        assertTrue(planner.find(8, -20, 8, new Terrain(Material.ANCIENT_DEBRIS), template).isEmpty());
    }

    private record Terrain(Material material) implements FakeBasePlacementPlanner.BlockView {
        @Override
        public int minHeight() { return -64; }
        @Override
        public int maxHeight() { return 320; }
        @Override
        public boolean isChunkLoaded(int x, int z) { return x == 0 && z == 0; }
        @Override
        public boolean isAir(int x, int y, int z) { return y >= -24; }
        @Override
        public boolean isSafeFloor(int x, int y, int z) { return y < -24; }
        @Override
        public Material oreHost(int x, int y, int z) { return isAir(x, y, z) ? Material.AIR : material; }
    }
}
