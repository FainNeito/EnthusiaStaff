package net.enthusia.staff.paper.tester;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.bukkit.Material;

enum FakeOreKind {
    DIAMOND(Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE),
    GOLD(Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE),
    EMERALD(Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE),
    IRON(Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE),
    ANCIENT_DEBRIS(Material.ANCIENT_DEBRIS, Material.ANCIENT_DEBRIS);

    private final Material stone;
    private final Material deepslate;

    FakeOreKind(Material stone, Material deepslate) {
        this.stone = stone;
        this.deepslate = deepslate;
    }

    static FakeOreKind parse(String value) {
        return valueOf(value.replace('-', '_').toUpperCase(Locale.ROOT));
    }

    static List<String> labels() {
        return Arrays.stream(values()).map(FakeOreKind::label).toList();
    }

    String label() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    boolean acceptsHost(Material host) {
        return this == ANCIENT_DEBRIS ? host == Material.NETHERRACK
                : host == Material.STONE || host == Material.DEEPSLATE;
    }

    String probeLabel() {
        return this == ANCIENT_DEBRIS ? "Fake ancient debris" : "Fake " + label() + " ore";
    }

    Material forHost(Material host) {
        return host == Material.DEEPSLATE ? deepslate : stone;
    }
}
