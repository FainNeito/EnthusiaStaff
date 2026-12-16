package net.enthusia.staff.paper.punishment;

import java.util.List;
import java.util.Set;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;

/**
 * Six broad staff-facing navigation groups. Family/ID/escalation semantics are
 * deliberately unchanged; unknown future families go to OTHER.
 */
enum PunishmentGuiCategory {
    CHAT("chat", "Chat & Communication", "Chat abuse, harassment, language and spam",
            Material.WRITABLE_BOOK, StaffMessageStyle.THEME_COPPER,
            Set.of("chat", "spam", "language", "politics", "hate", "harassment")),
    GAMEPLAY("gameplay", "Cheating & Gameplay", "Unfair clients, exploits and disruption",
            Material.DIAMOND_SWORD, NamedTextColor.GOLD,
            Set.of("cheating", "exploit", "mechanics", "complicity")),
    SAFETY("safety", "Safety & Privacy", "Threats, dangerous conduct and private information",
            Material.SHIELD, NamedTextColor.RED,
            Set.of("safety", "privacy")),
    ACCOUNTS("accounts", "Accounts & Evasion", "Account misuse, evasion and impersonation",
            Material.ENDER_EYE, StaffMessageStyle.THEME_COPPER,
            Set.of("account", "evasion", "identity")),
    COMMUNITY("community", "Community & Conduct", "Advertising, reports and public conduct",
            Material.LECTERN, NamedTextColor.GREEN,
            Set.of("advertising", "reports", "staff", "dishonesty", "content")),
    ECONOMY("economy", "Economy & Reputation", "Market rules and reputation abuse",
            Material.GOLD_INGOT, NamedTextColor.GREEN,
            Set.of("market", "reputation")),
    OTHER("other", "Other Rules", "Additional configured reasons", Material.MAP,
            NamedTextColor.GRAY, Set.of());

    private static final Set<String> MAPPED_FAMILIES = List.of(values()).stream()
            .filter(category -> category != OTHER)
            .flatMap(category -> category.families.stream())
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private final String id;
    private final String title;
    private final String description;
    private final Material material;
    private final TextColor color;
    private final Set<String> families;

    PunishmentGuiCategory(String id, String title, String description, Material material,
            TextColor color, Set<String> families) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.material = material;
        this.color = color;
        this.families = Set.copyOf(families);
    }

    String id() { return id; }
    String title() { return title; }
    String description() { return description; }
    Material material() { return material; }
    TextColor color() { return color; }
    Set<String> families() { return families; }

    boolean includes(String family) {
        return this == OTHER ? !MAPPED_FAMILIES.contains(family) : families.contains(family);
    }

    static PunishmentGuiCategory forFamily(String family) {
        for (PunishmentGuiCategory category : values()) {
            if (category != OTHER && category.families.contains(family)) {
                return category;
            }
        }
        return OTHER;
    }

    static PunishmentGuiCategory byId(String id) {
        for (PunishmentGuiCategory category : values()) {
            if (category.id.equals(id)) {
                return category;
            }
        }
        return null;
    }

    static List<PunishmentGuiCategory> ordered() {
        return List.of(values());
    }
}
