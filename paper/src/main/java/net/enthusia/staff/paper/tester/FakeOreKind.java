package net.enthusia.staff.paper.tester;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.bukkit.Material;

enum FakeOreKind {
    DIAMOND(Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE),
    GOLD(Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE),
    EMERALD(Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE),
    IRON(Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE);

    private final Material stone;
    private final Material deepslate;

    FakeOreKind(Material stone, Material deepslate) {
        this.stone = stone;
        this.deepslate = deepslate;
    }

    static FakeOreKind parse(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }

    static List<String> labels() {
        return Arrays.stream(values()).map(FakeOreKind::label).toList();
    }

    String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    Material forHost(Material host) {
        return host == Material.DEEPSLATE ? deepslate : stone;
    }
}
