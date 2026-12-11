package net.enthusia.staff.paper.tester;

import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;
import net.enthusia.staff.paper.tester.FakeBasePlacementPlanner.Anchor;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

/** Immutable command-time staff position. No player, world or mutable Location crosses the handoff here. */
record FakeBaseSite(UUID worldId, Anchor anchor) {
    FakeBaseSite(UUID worldId, Location feet) {
        this(worldId, new Anchor(feet.getBlockX(), feet.getBlockY(), feet.getBlockZ()));
    }

    static FakeBaseSite capture(Player staff) {
        return new FakeBaseSite(staff.getWorld().getUID(), staff.getLocation());
    }

    /** Run on the target's entity thread both before audit and immediately before rendering. */
    Status check(Player target, FakeBaseTemplate template) {
        World world = target.getWorld();
        return check(world.getUID(), target.getLocation(), template, new FakeBaseWorldBlockView(world),
                () -> target.getServer().isOwnedByCurrentRegion(world, anchor.chunkX(), anchor.chunkZ()),
                target::isChunkSent);
    }

    Status check(UUID targetWorld, Location position, FakeBaseTemplate template,
            FakeBasePlacementPlanner.BlockView blocks, BooleanSupplier ownsChunk, LongPredicate chunkSent) {
        if (!worldId.equals(targetWorld)) {
            return Status.WRONG_WORLD;
        }
        if (FakeBasePresentation.distanceSquared(position, anchor) > FakeBaseManager.MAX_DISTANCE * FakeBaseManager.MAX_DISTANCE) {
            return Status.OUT_OF_RANGE;
        }
        if (!ownsChunk.getAsBoolean()) {
            return Status.OTHER_REGION;
        }
        if (!blocks.isChunkLoaded(anchor.chunkX(), anchor.chunkZ())) {
            return Status.CHUNK_UNLOADED;
        }
        if (!chunkSent.test(Chunk.getChunkKey(anchor.chunkX(), anchor.chunkZ()))) {
            return Status.CHUNK_NOT_SENT;
        }
        if (!FakeBasePlacementPlanner.avoidsPlayer(anchor, template,
                position.getBlockX(), position.getBlockY(), position.getBlockZ())) {
            return Status.TARGET_OVERLAP;
        }
        return FakeBasePlacementPlanner.checkBase(anchor, blocks, template);
    }

    enum Status {
        READY(""),
        WRONG_WORLD("The player must be in the same world as your chosen spot."),
        OUT_OF_RANGE("Choose a spot within 48 blocks of the player."),
        OTHER_REGION("That spot belongs to a different server region. Choose a spot closer to the player."),
        CHUNK_UNLOADED("The chunk at your chosen spot is not loaded."),
        CHUNK_NOT_SENT("The player hasn't received that chunk yet. Wait or choose a closer spot."),
        TARGET_OVERLAP("Part of the base would overlap the player. Wait for them to move."),
        CHUNK_EDGE("The base crosses a chunk boundary. Stand nearer the center of the chunk."),
        WORLD_HEIGHT("The base would extend past the world's build limits."),
        BLOCK_CONFLICT("Real blocks occupy the base. For the standard base, find a clear 7x7 area five blocks high."),
        INTERIOR_BLOCKED("The center needs a clear 5x5 space four blocks high, starting at your feet."),
        UNSAFE_FLOOR("Stand on a solid, safe 5x5 floor. The base is centered at your feet."),
        NO_BURIED_VEIN("No suitable enclosed ore pocket was found in the player's loaded chunk.");

        private final String message;

        Status(String message) {
            this.message = message;
        }

        String rejection() {
            return "Nothing shown. " + message;
        }

        boolean retryable(int remaining) {
            return this == CHUNK_NOT_SENT && remaining > 0;
        }
    }
}
