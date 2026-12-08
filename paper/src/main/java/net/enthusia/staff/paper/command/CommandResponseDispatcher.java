package net.enthusia.staff.paper.command;

import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import net.enthusia.staff.paper.presentation.StaffMessageBlockStyle;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

final class CommandResponseDispatcher {
    private final Plugin plugin;

    CommandResponseDispatcher(Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    void send(CommandSender sender, Component message) {
        send(sender, List.of(message));
    }

    void send(CommandSender sender, List<Component> messages) {
        List<Component> immutable = StaffMessageBlockStyle.style(List.copyOf(messages));
        execute(sender, () -> immutable.forEach(sender::sendMessage));
    }

    private static void deliverIfOnline(Player player, Runnable delivery) {
        if (player.isOnline()) {
            delivery.run();
        }
    }

    /** Execute permission-sensitive messages on the recipient's owning scheduler. */
    void execute(CommandSender sender, Runnable delivery) {
        Objects.requireNonNull(sender, "sender");
        Objects.requireNonNull(delivery, "delivery");
        try {
            if (sender instanceof Player player) {
                boolean scheduled = player.getScheduler().execute(
                        plugin,
                        () -> deliverIfOnline(player, delivery),
                        () -> plugin.getLogger().fine(
                                "Command response was discarded because the sender disconnected"
                        ),
                        1L
                );
                if (!scheduled) {
                    plugin.getLogger().fine("Command response sender is no longer schedulable");
                }
                return;
            }
            plugin.getServer().getGlobalRegionScheduler().execute(plugin, delivery);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Unable to deliver command response", exception);
        }
    }
}
