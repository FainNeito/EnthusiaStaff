package net.enthusia.staff.paper.tester;

import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

final class FakeBaseCommandRouter {
    private static final String CREATE = "create";
    private static final String ORE = "ore";
    private static final String EXTEND = "extend";
    private static final String CLEAR = "clear";
    private static final String TELEPORT = "teleport";
    private static final String STATUS = "status";
    private static final int ACTION_ARGUMENT_COUNT = 2;
    private static final int TARGET_ARGUMENT_COUNT = 3;
    private static final int TEMPLATE_ARGUMENT_COUNT = 4;
    private static final List<String> ACTIONS = List.of(CREATE, ORE, EXTEND, CLEAR, TELEPORT, STATUS);

    private final JavaPlugin plugin;
    private final FakeBaseManager manager;
    private final String commandPrefix;

    FakeBaseCommandRouter(JavaPlugin plugin, FakeBaseManager manager) {
        this(plugin, manager, "/cheattester base");
    }

    FakeBaseCommandRouter(JavaPlugin plugin, FakeBaseManager manager, String commandPrefix) {
        this.plugin = java.util.Objects.requireNonNull(plugin, "plugin");
        this.manager = java.util.Objects.requireNonNull(manager, "manager");
        this.commandPrefix = java.util.Objects.requireNonNull(commandPrefix, "commandPrefix");
    }

    boolean handle(Player staff, String[] args) {
        if (!manager.authorized(staff)) {
            staff.sendMessage(StaffMessageStyle.style(Component.text(
                    "Fake-base controls require authorized active staff mode.", NamedTextColor.RED)));
            return true;
        }
        if (args.length < ACTION_ARGUMENT_COUNT) {
            return usage(staff);
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (STATUS.equals(action)) {
            return status(staff, args);
        }
        return handleTargetAction(staff, args, action);
    }

    private boolean handleTargetAction(Player staff, String[] args, String action) {
        boolean canSelectTemplate = CREATE.equals(action) || ORE.equals(action);
        if (args.length != TARGET_ARGUMENT_COUNT && !(canSelectTemplate && args.length == TEMPLATE_ARGUMENT_COUNT)) {
            return usage(staff);
        }
        Player target = plugin.getServer().getPlayerExact(args[2]);
        // getPlayerExact resolves an online player. Re-check probe targets on their own scheduler.
        if (target == null) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("That player is not online on this backend.", NamedTextColor.RED)));
            return true;
        }
        if (staff.getUniqueId().equals(target.getUniqueId()) && canSelectTemplate) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("Choose another player for this probe.", NamedTextColor.RED)));
            return true;
        }
        String templateName = args.length == TEMPLATE_ARGUMENT_COUNT ? args[3] : null;
        return dispatch(staff, target, action, templateName);
    }

    private boolean dispatch(Player staff, Player target, String action, String templateName) {
        switch (action) {
            case CREATE -> {
                if (templateName == null) {
                    manager.create(staff, target);
                } else {
                    manager.createSchematic(staff, target, templateName);
                }
            }
            case ORE -> createOre(staff, target, templateName);
            case EXTEND -> manager.extend(staff, target);
            case CLEAR -> manager.clear(staff, target);
            case TELEPORT -> manager.teleport(staff, target);
            default -> {
                return usage(staff);
            }
        }
        return true;
    }

    private void createOre(Player staff, Player target, String oreName) {
        FakeOreKind kind;
        try {
            kind = oreName == null ? FakeOreKind.DIAMOND : FakeOreKind.parse(oreName);
        } catch (IllegalArgumentException exception) {
            staff.sendMessage(StaffMessageStyle.style(Component.text(
                    "Available ores: " + String.join(", ", FakeOreKind.labels()), NamedTextColor.YELLOW)));
            return;
        }
        manager.create(staff, target, FakeBaseTemplate.ore(kind));
    }

    List<String> tabComplete(Player staff, String[] args) {
        if (!manager.authorized(staff)) {
            return List.of();
        }
        if (args.length == ACTION_ARGUMENT_COUNT) {
            return CheatTesterCommand.filter(ACTIONS, args[1]);
        }
        if (args.length == TARGET_ARGUMENT_COUNT && !STATUS.equalsIgnoreCase(args[1])) {
            return CheatTesterCommand.filter(
                    plugin.getServer().getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
        }
        if (args.length == TEMPLATE_ARGUMENT_COUNT && ORE.equalsIgnoreCase(args[1])) {
            return CheatTesterCommand.filter(FakeOreKind.labels(), args[3]);
        }
        return List.of();
    }

    private boolean status(Player staff, String[] args) {
        if (args.length != ACTION_ARGUMENT_COUNT) {
            return usage(staff);
        }
        List<String> lines = manager.statusLines(staff);
        if (lines.isEmpty()) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("No controllable visual probes are active.", NamedTextColor.GRAY)));
            return true;
        }
        staff.sendMessage(StaffMessageStyle.style(Component.text("Active visual probes:", NamedTextColor.GOLD)));
        for (String line : lines) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("• " + line, NamedTextColor.GRAY)));
        }
        return true;
    }

    private boolean usage(Player staff) {
        staff.sendMessage(StaffMessageStyle.style(Component.text(
                "Usage: " + commandPrefix + " create <player> [schematic] | ore <player> [ore] | extend/clear/teleport <player> | status"
                        + "\nCreate centers the base at your feet. The named player sees it; ore stays near them.",
                NamedTextColor.YELLOW
        )));
        return true;
    }
}
