package net.enthusia.staff.paper.tester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Path;
import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FakeBaseSchematicLibraryTest {
    private static final String CABIN = "cabin";
    private static final String STAIRS = "minecraft:oak_stairs[facing=east,half=bottom]";
    private static final CompoundBinaryTag PALETTE = CompoundBinaryTag.builder()
            .putInt("minecraft:air", 0)
            .putInt(STAIRS, 130)
            .build();

    @TempDir
    Path uploads;

    @Test
    void importsAnUploadedGzippedSpongeV3AndPreservesStateAndCoordinates() throws IOException {
        CompoundBinaryTag blocks = CompoundBinaryTag.builder()
                .put("Palette", PALETTE)
                .putByteArray("Data", new byte[]{0, (byte) 130, 1, 0, 0})
                .build();
        CompoundBinaryTag root = CompoundBinaryTag.builder()
                .put("Schematic", header(3, 2).put("Blocks", blocks).build()).build();
        BinaryTagIO.writer().write(root, uploads.resolve("cabin.schem"), BinaryTagIO.Compression.GZIP);

        FakeBaseTemplate template = new FakeBaseSchematicLibrary(uploads).load(CABIN);
        assertEquals("CREATE_SCHEM_cabin", template.auditCreateReason());
        assertEquals(1, template.cells().size());
        assertEquals(new FakeBaseTemplate.Cell(0, 1, -1, Material.OAK_STAIRS, STAIRS), template.cells().getFirst());
    }

    @Test
    void importsSpongeV2AndUsesXFastestThenZThenY() throws IOException {
        CompoundBinaryTag root = header(2, 2)
                .put("Palette", PALETTE)
                .putByteArray("BlockData", new byte[]{0, 0, 0, (byte) 130, 1})
                .build();

        var template = FakeBaseSchematicLibrary.decode(CABIN, root);
        assertEquals(new FakeBaseTemplate.Cell(0, 1, 0, Material.OAK_STAIRS, STAIRS), template.cells().getFirst());
    }

    @Test
    void rejectsExternalNamesAndOversizedFootprints() {
        var library = new FakeBaseSchematicLibrary(uploads);
        assertThrows(IllegalArgumentException.class, () -> library.load("../cabin"));
        assertThrows(IllegalArgumentException.class, () -> library.load("C:\\cabin"));
        assertThrows(IllegalArgumentException.class, () ->
                FakeBaseSchematicLibrary.decode(CABIN, header(2, 15).build()));
    }

    @Test
    void rejectsTruncatedExtraAndUndefinedBlockIndices() {
        assertMalformed(new byte[]{0, 0, 0, (byte) 130});
        assertMalformed(new byte[]{0, 0, 0, 0, 0});
        assertMalformed(new byte[]{0, 0, 0, 3});
    }

    private static void assertMalformed(byte[] data) {
        CompoundBinaryTag root = header(2, 2).put("Palette", PALETTE).putByteArray("BlockData", data).build();
        assertThrows(IOException.class, () -> FakeBaseSchematicLibrary.decode(CABIN, root));
    }

    private static CompoundBinaryTag.Builder header(int version, int width) {
        return CompoundBinaryTag.builder().putInt("Version", version)
                .putShort("Width", (short) width).putShort("Length", (short) 2).putShort("Height", (short) 1);
    }
}
