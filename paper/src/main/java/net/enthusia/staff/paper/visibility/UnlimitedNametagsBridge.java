package net.enthusia.staff.paper.visibility;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** Keeps separately tracked packet nametags in sync with the backend visibility policy. */
final class UnlimitedNametagsBridge {
    private static final String PACKAGE = "org.alexdev.unlimitednametags.api.";
    private final Object api;
    private final Method displays;
    private final Method hide;
    private final JavaPlugin plugin;

    private UnlimitedNametagsBridge(Object api, Method displays, Method hide, JavaPlugin plugin) {
        this.api = api;
        this.displays = displays;
        this.hide = hide;
        this.plugin = plugin;
    }

    @SuppressWarnings("PMD.UseProperClassLoader")
    // The optional API classes belong to the installed nametag plugin.
    static UnlimitedNametagsBridge connect(JavaPlugin plugin, DefaultStaffVisibilityService visibility) {
        var manager = plugin.getServer().getPluginManager();
        Plugin tags = manager.getPlugin("UnlimitedNameTags");
        if (tags == null || !tags.isEnabled()) {
            return null;
        }
        try {
            ClassLoader loader = tags.getClass().getClassLoader();
            Class<?> apiType = loader.loadClass(PACKAGE + "UNTPaperAPI");
            Class<?> displayType = loader.loadClass(PACKAGE + "UntNametagDisplayCore");
            Class<? extends Event> visibilityEvent = loader
                    .loadClass(PACKAGE + "event.PlayerNametagVisibilityEvent").asSubclass(Event.class);
            Method owner = visibilityEvent.getMethod("getOwner");
            Method viewer = visibilityEvent.getMethod("getViewer");
            Method setVisible = visibilityEvent.getMethod("setVisible", boolean.class);
            var bridge = new UnlimitedNametagsBridge(apiType.getMethod("getInstance").invoke(null),
                    apiType.getMethod("getPacketDisplayText", Player.class),
                    displayType.getMethod("hideFromViewer", UUID.class), plugin);
            manager.registerEvent(visibilityEvent, new Listener() { }, EventPriority.HIGHEST, (listener, event) -> {
                try {
                    Player tagOwner = (Player) owner.invoke(event);
                    Player tagViewer = (Player) viewer.invoke(event);
                    if (!visibility.canSee(tagViewer.getUniqueId(), tagOwner.getUniqueId())) {
                        setVisible.invoke(event, false);
                    }
                } catch (ReflectiveOperationException exception) {
                    throw new org.bukkit.event.EventException(exception);
                }
            }, plugin);
            return bridge;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "UnlimitedNameTags visibility bridge unavailable", exception);
            return null;
        }
    }

    void hide(Player viewer, Player target) {
        try {
            for (Object display : (Collection<?>) displays.invoke(api, target)) {
                hide.invoke(display, viewer.getUniqueId());
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException exception) {
            plugin.getLogger().log(Level.FINE, "Could not remove a hidden staff nametag", exception);
        }
    }
}
