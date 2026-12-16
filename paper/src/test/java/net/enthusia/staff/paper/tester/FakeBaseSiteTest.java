package net.enthusia.staff.paper.tester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.enthusia.staff.paper.tester.FakeBasePlacementPlanner.Anchor;
import net.enthusia.staff.paper.tester.FakeBaseSite.Status;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

final class FakeBaseSiteTest {
    private static final UUID WORLD = UUID.randomUUID();
    private static final FakeBaseTemplate BASE = FakeBaseTemplate.standard();
    // In a different but visible chunk from the staff member.
    private final Location target = new Location(null, 8.5, -25, 8.5);
    private final Location feet = new Location(null, -7.2, -24.25, 8.75);
    private final FakeBaseSite site = new FakeBaseSite(WORLD, feet);
    private final Terrain terrain = new Terrain();

    @Test
    void exactStaffBlockIsFrozenBeforeTargetHandoffOrSchematicLoad() {
        feet.add(100, 20, 64);
        target.add(1, 0, 1);
        assertEquals(new Anchor(-8, -25, 8), site.anchor());
        assertEquals(Status.READY, check(site, BASE));
        assertEquals(Status.READY, check(site, schematic()));
        assertTrue(terrain.reads > 0);
    }

    @Test
    void wrongWorldOrOutsideDistanceDoesNotInspectAnyChunk() {
        assertEquals(Status.WRONG_WORLD, site.check(UUID.randomUUID(), target, BASE, terrain,
                () -> fail("origin is in another world"), key -> fail("wrong client world")));
        target.setX(40.5);
        assertEquals(Status.READY, check(site, BASE));
        target.setX(40.51);
        assertEquals(Status.OUT_OF_RANGE, site.check(WORLD, target, BASE, terrain,
                () -> fail("out of range"), key -> fail("out of range")));
    }

    @Test
    void unownedUnloadedAndUnsentChunksFailBeforeAnyBlockRead() {
        assertEquals(Status.OTHER_REGION, site.check(WORLD, target, BASE, terrain,
                () -> false, key -> fail("not in the target region")));
        assertEquals(0, terrain.chunkChecks);
        terrain.loaded = false;
        assertEquals(Status.CHUNK_UNLOADED, site.check(WORLD, target, BASE, terrain,
                () -> true, key -> fail("unloaded chunk")));
        terrain.loaded = true;
        Status pending = site.check(WORLD, target, BASE, terrain, () -> true, key -> false);
        assertEquals(Status.CHUNK_NOT_SENT, pending);
        assertTrue(pending.retryable(1));
        assertFalse(pending.retryable(0));
        assertEquals(0, terrain.reads);
        assertEquals(Status.READY, check(site, BASE));
    }

    @Test
    void doesNotSlideTheAnchorToMakeAChunkEdgeOrHeightFit() {
        assertEquals(Status.CHUNK_EDGE, check(new FakeBaseSite(WORLD, new Anchor(-3, -25, 8)), BASE));
        assertEquals(Status.CHUNK_EDGE, check(new FakeBaseSite(WORLD, new Anchor(-2, -25, 8)), schematic()));
        target.setY(-64);
        assertEquals(Status.WORLD_HEIGHT, check(new FakeBaseSite(WORLD, new Anchor(-8, -64, 8)), BASE));
        assertEquals(0, terrain.reads);
    }

    @Test
    void eachConflictReportsTheRightRemedyInsteadOfRelocatingOrOverwriting() {
        terrain.solid = Optional.of(new Anchor(-8, -21, 8));
        assertEquals(Status.BLOCK_CONFLICT, check(site, BASE));
        terrain.solid = Optional.of(new Anchor(-8, -25, 8));
        assertEquals(Status.INTERIOR_BLOCKED, check(site, BASE));
        terrain.solid = Optional.empty();
        terrain.safeFloor = false;
        assertEquals(Status.UNSAFE_FLOOR, check(site, BASE));
    }

    @Test
    void movementOrBlockChangeDuringAuditIsRecheckedAtTheSameAnchor() {
        assertEquals(Status.READY, check(site, BASE));
        target.setX(-5.0);
        assertEquals(Status.TARGET_OVERLAP, check(site, BASE));
        target.setX(9.0);
        terrain.solid = Optional.of(new Anchor(-8, -21, 8));
        assertEquals(Status.BLOCK_CONFLICT, check(site, BASE));
        assertEquals(new Anchor(-8, -25, 8), site.anchor());
    }

    @Test
    void reasonsArePrivateCoordinateFreeCodesAndOnlyVisibilityCanRetry() {
        for (Status status : Status.values()) {
            assertEquals(status == Status.CHUNK_NOT_SENT, status.retryable(5));
            assertTrue(status.name().matches("[A-Z_]{1,64}"));
            if (status != Status.READY) {
                assertTrue(status.rejection().startsWith("Nothing shown. "));
                assertFalse(status.rejection().contains(WORLD.toString()));
                assertFalse(status.rejection().contains("-25"));
            }
        }
    }

    private Status check(FakeBaseSite requested, FakeBaseTemplate template) {
        return requested.check(WORLD, target, template, terrain, () -> true,
                key -> key == Chunk.getChunkKey(-1, 0));
    }

    private static FakeBaseTemplate schematic() {
        return FakeBaseTemplate.schematic("lantern", List.of(
                new FakeBaseTemplate.Cell(0, 1, 0, Material.LANTERN)));
    }

    private static final class Terrain implements FakeBasePlacementPlanner.BlockView {
        private boolean loaded = true;
        private boolean safeFloor = true;
        private int reads;
        private int chunkChecks;
        private Optional<Anchor> solid = Optional.empty();

        @Override public int minHeight() { return -64; }
        @Override public int maxHeight() { return 320; }

        @Override
        public boolean isChunkLoaded(int x, int z) {
            chunkChecks++;
            assertEquals(-1, x);
            assertEquals(0, z);
            return loaded;
        }

        @Override
        public boolean isAir(int x, int y, int z) {
            assertWithinChunk(x, z);
            return y >= -25 && solid.filter(new Anchor(x, y, z)::equals).isEmpty();
        }

        @Override
        public boolean isSafeFloor(int x, int y, int z) {
            assertWithinChunk(x, z);
            return safeFloor && y == -26;
        }

        private void assertWithinChunk(int x, int z) {
            reads++;
            assertTrue(loaded);
            assertEquals(-1, x >> 4);
            assertEquals(0, z >> 4);
        }
    }
}
