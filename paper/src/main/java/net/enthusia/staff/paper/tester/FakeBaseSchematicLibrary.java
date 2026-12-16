package net.enthusia.staff.paper.tester;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import net.kyori.adventure.nbt.BinaryTagIO;
import net.kyori.adventure.nbt.CompoundBinaryTag;
import net.kyori.adventure.nbt.IntBinaryTag;
import org.bukkit.Material;

/** Loads only the visual block palette of an uploaded Sponge schematic. */
final class FakeBaseSchematicLibrary {
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_-]{0,39}");
    private static final int MAX_BYTES = 256 * 1024;
    private static final int MAX_PALETTE_SIZE = 512;
    private static final int MAX_BLOCK_STATE_LENGTH = 256;
    private final Path directory;

    FakeBaseSchematicLibrary(Path directory) {
        this.directory = directory;
    }

    FakeBaseTemplate load(String name) throws IOException {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Use a lowercase schematic name with letters, numbers, dashes or underscores.");
        }
        Files.createDirectories(directory);
        Path file = directory.resolve(name + ".schem");
        if (Files.isSymbolicLink(directory) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Schematic " + name + ".schem was not found in the plugin's schematics folder.");
        }
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] compressed = readBounded(input);
            try (InputStream gzip = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
                byte[] data = readBounded(gzip);
                return decode(name, BinaryTagIO.reader(MAX_BYTES).read(new ByteArrayInputStream(data)));
            }
        }
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) {
            throw new IOException("Schematic exceeds size limit");
        }
        return bytes;
    }

    static FakeBaseTemplate decode(String name, CompoundBinaryTag root) throws IOException {
        CompoundBinaryTag schematic = root.getCompound("Schematic", root);
        int version = schematic.getInt("Version");
        if (version != 2 && version != 3) {
            throw new IllegalArgumentException("Export this build as a Sponge v2 or v3 .schem file.");
        }
        int width = schematic.getShort("Width");
        int length = schematic.getShort("Length");
        int height = schematic.getShort("Height");
        validateDimensions(width, length, height);
        CompoundBinaryTag blocks = version == 3 ? schematic.getCompound("Blocks") : schematic;
        Map<Integer, PaletteEntry> palette = readPalette(blocks.getCompound("Palette"));
        byte[] blockData = blocks.getByteArray(version == 3 ? "Data" : "BlockData");
        return FakeBaseTemplate.schematic(name, decodeCells(width, length, height, palette, blockData));
    }

    private static void validateDimensions(int width, int length, int height) {
        if (width < 1 || width > FakeBaseTemplate.MAX_SCHEMATIC_WIDTH
                || length < 1 || length > FakeBaseTemplate.MAX_SCHEMATIC_WIDTH
                || height < 1 || height > FakeBaseTemplate.MAX_SCHEMATIC_HEIGHT) {
            throw new IllegalArgumentException("Schematic dimensions must fit within 14 × 16 × 14 (width × height × length).");
        }
    }

    private static Map<Integer, PaletteEntry> readPalette(CompoundBinaryTag palette) throws IOException {
        if (palette.isEmpty() || palette.size() > MAX_PALETTE_SIZE) {
            throw new IOException("Invalid schematic palette size");
        }
        Map<Integer, PaletteEntry> entries = new HashMap<>();
        for (var tagged : palette) {
            if (!(tagged.getValue() instanceof IntBinaryTag index) || index.value() < 0
                    || entries.putIfAbsent(index.value(), readState(tagged.getKey())) != null) {
                throw new IOException("Invalid or duplicate schematic palette index");
            }
        }
        return entries;
    }

    private static PaletteEntry readState(String state) {
        int properties = state.indexOf('[');
        String base = properties < 0 ? state : state.substring(0, properties);
        Material material = Material.matchMaterial(base);
        if (state.length() > MAX_BLOCK_STATE_LENGTH
                || material == null || !material.getKey().toString().equals(base)) {
            throw new IllegalArgumentException("The schematic contains a block this server doesn't support.");
        }
        return new PaletteEntry(material, state);
    }

    private static List<FakeBaseTemplate.Cell> decodeCells(
            int width, int length, int height, Map<Integer, PaletteEntry> palette, byte[] data
    ) throws IOException {
        ByteArrayInputStream indices = new ByteArrayInputStream(data);
        List<FakeBaseTemplate.Cell> cells = new ArrayList<>();
        for (int index = 0; index < width * length * height; index++) {
            PaletteEntry entry = palette.get(readPaletteIndex(indices));
            if (entry == null) {
                throw new IOException("Unknown schematic palette index");
            }
            if (isTransparent(entry.material())) {
                continue;
            }
            int x = index % width - width / 2;
            int z = index / width % length - length / 2;
            int y = index / (width * length) + 1;
            cells.add(new FakeBaseTemplate.Cell(x, y, z, entry.material(), entry.state()));
        }
        if (indices.available() != 0) {
            throw new IOException("Extra schematic block data");
        }
        return cells;
    }

    private static boolean isTransparent(Material material) {
        return material == Material.AIR || material == Material.CAVE_AIR
                || material == Material.VOID_AIR || material == Material.STRUCTURE_VOID;
    }

    private static int readPaletteIndex(ByteArrayInputStream indices) throws IOException {
        int index = 0;
        for (int shift = 0; shift <= 28; shift += 7) {
            int part = indices.read();
            if (part < 0 || (shift == 28 && part > 7)) {
                break;
            }
            index |= (part & 0x7f) << shift;
            if ((part & 0x80) == 0) {
                return index;
            }
        }
        throw new IOException("Invalid schematic palette index encoding");
    }

    private record PaletteEntry(Material material, String state) { }
}
