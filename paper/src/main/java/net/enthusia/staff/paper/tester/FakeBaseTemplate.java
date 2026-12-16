package net.enthusia.staff.paper.tester;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

/** An immutable set of virtual blocks. No cell represents a real-world mutation. */
final class FakeBaseTemplate {
    static final int RADIUS = 3;
    static final int HEIGHT = 4;
    static final int MAX_BLOCKS = 160;
    private static final FakeBaseTemplate STANDARD = buildStandard();

    static final int MAX_SCHEMATIC_WIDTH = 14;
    static final int MAX_SCHEMATIC_HEIGHT = 16;
    private static final int MAX_SCHEMATIC_BLOCKS = 1536;

    private final List<Cell> cells;
    private final String label;
    private final FakeOreKind ore;
    private final String auditCreateReason;
    private final int minY;
    private final int maxY;
    private final int radius;

    private FakeBaseTemplate(List<Cell> cells, String label, FakeOreKind ore, int maximum, String auditCreateReason) {
        if (cells.isEmpty() || cells.size() > maximum) {
            throw new IllegalArgumentException("Template has no blocks or exceeds " + maximum + " visible blocks.");
        }
        this.cells = List.copyOf(cells);
        this.label = label;
        this.ore = ore;
        this.auditCreateReason = auditCreateReason;
        this.minY = cells.stream().mapToInt(Cell::y).min().orElseThrow();
        this.maxY = cells.stream().mapToInt(Cell::y).max().orElseThrow();
        this.radius = cells.stream().mapToInt(cell -> Math.max(Math.abs(cell.x()), Math.abs(cell.z())))
                .max().orElseThrow();
    }

    static FakeBaseTemplate ore(FakeOreKind ore) {
        Material stoneVariant = ore.forHost(Material.STONE);
        List<Cell> vein = ore == FakeOreKind.ANCIENT_DEBRIS
                ? List.of(new Cell(0, -4, 0, stoneVariant), new Cell(1, -4, 0, stoneVariant))
                : List.of(
                new Cell(0, -4, 0, stoneVariant),
                new Cell(1, -4, 0, stoneVariant),
                new Cell(0, -4, 1, stoneVariant),
                new Cell(1, -5, 1, stoneVariant)
        );
        return new FakeBaseTemplate(vein, ore.probeLabel(), ore, MAX_BLOCKS, "CREATE_ORE_" + ore.name());
    }

    static FakeBaseTemplate schematic(String name, List<Cell> cells) {
        return new FakeBaseTemplate(cells, "Fake base (" + name + ")", null, MAX_SCHEMATIC_BLOCKS, "CREATE_SCHEM_" + name);
    }

    String label() {
        return label;
    }

    FakeOreKind ore() {
        return ore;
    }

    String auditCreateReason() {
        return auditCreateReason;
    }

    int minY() {
        return minY;
    }

    int maxY() {
        return maxY;
    }

    int radius() {
        return radius;
    }

    static FakeBaseTemplate standard() {
        return STANDARD;
    }

    List<Cell> cells() {
        return cells;
    }

    void validateStates() {
        cells.stream().map(Cell::state).filter(Objects::nonNull).distinct().forEach(Bukkit::createBlockData);
    }

    private static FakeBaseTemplate buildStandard() {
        List<Cell> cells = new ArrayList<>();
        addWalls(cells);
        addRoof(cells);
        return new FakeBaseTemplate(cells, "Fake base", null, MAX_BLOCKS, "CREATE");
    }

    private static void addWalls(List<Cell> cells) {
        for (int y = 1; y < HEIGHT; y++) {
            for (int x = -RADIUS; x <= RADIUS; x++) {
                for (int z = -RADIUS; z <= RADIUS; z++) {
                    if (wallCell(x, z) && !doorway(x, y, z)) {
                        cells.add(new Cell(x, y, z, wallMaterial(x, y, z)));
                    }
                }
            }
        }
    }

    private static void addRoof(List<Cell> cells) {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                cells.add(new Cell(x, HEIGHT, z, Material.POLISHED_BLACKSTONE_BRICKS));
            }
        }
    }

    private static boolean wallCell(int x, int z) {
        return Math.abs(x) == RADIUS || Math.abs(z) == RADIUS;
    }

    private static boolean doorway(int x, int y, int z) {
        return z == -RADIUS && x == 0 && y <= 2;
    }

    private static Material wallMaterial(int x, int y, int z) {
        return window(x, y, z) ? Material.TINTED_GLASS : Material.DEEPSLATE_TILES;
    }

    private static boolean window(int x, int y, int z) {
        return y == 2 && ((Math.abs(x) == RADIUS && z == 0) || (Math.abs(z) == RADIUS && x == 0));
    }

    record Cell(int x, int y, int z, Material material, String state) {
        Cell(int x, int y, int z, Material material) {
            this(x, y, z, material, null);
        }

        BlockData blockData() {
            return state == null ? material.createBlockData() : Bukkit.createBlockData(state);
        }
    }
}
