package net.enthusia.staff.paper.tester;

import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;

final class FakeBasePresentation {
    private static final String COMMAND_PREFIX = "/fakebase ";

    private FakeBasePresentation() {
    }

    static double distanceSquared(Location location, FakeBasePlacementPlanner.Anchor anchor) {
        double dx = location.getX() - (anchor.x() + 0.5D);
        double dy = location.getY() - anchor.y();
        double dz = location.getZ() - (anchor.z() + 0.5D);
        return dx * dx + dy * dy + dz * dz;
    }

    static Component controls(String prefix, String targetName, TextColor color, boolean allowTeleport) {
        Component controls = Component.text(prefix + " ", color)
                .append(Component.text("[Extend]", NamedTextColor.GREEN)
                        .clickEvent(ClickEvent.runCommand(COMMAND_PREFIX + "extend " + targetName)))
                .append(Component.space())
                .append(Component.text("[Clear]", NamedTextColor.RED)
                        .clickEvent(ClickEvent.runCommand(COMMAND_PREFIX + "clear " + targetName)));
        if (!allowTeleport) {
            return controls;
        }
        return controls.append(Component.space())
                .append(Component.text("[Teleport]", StaffMessageStyle.THEME_COPPER)
                        .clickEvent(ClickEvent.runCommand(COMMAND_PREFIX + "teleport " + targetName)));
    }
}
