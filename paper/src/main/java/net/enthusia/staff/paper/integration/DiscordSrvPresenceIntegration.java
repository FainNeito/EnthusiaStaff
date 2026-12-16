package net.enthusia.staff.paper.integration;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.logging.Level;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Bridges vanish to DiscordSRV's independent join, quit and achievement listeners. */
public final class DiscordSrvPresenceIntegration implements AutoCloseable {
    private static final String VANISH_HOOK = "github.scarsz.discordsrv.hooks.vanish.VanishHook";

    private final Plugin discordSrv;
    private final Set<Object> hooks;
    private final Object hook;
    private final Method sendLeaveMessage;
    private volatile boolean closed;

    private DiscordSrvPresenceIntegration(
            Plugin discordSrv, Set<Object> hooks, Object hook, Method sendLeaveMessage
    ) {
        this.discordSrv = discordSrv;
        this.hooks = hooks;
        this.hook = hook;
        this.sendLeaveMessage = sendLeaveMessage;
    }

    @SuppressWarnings("PMD.UseProperClassLoader") // Use the installed DiscordSRV plugin loader.
    public static Optional<DiscordSrvPresenceIntegration> discover(Plugin owner, Predicate<UUID> hidden) {
        Plugin discordSrv = owner.getServer().getPluginManager().getPlugin("DiscordSRV");
        if (discordSrv == null || !discordSrv.isEnabled()) {
            return Optional.empty();
        }
        try {
            Class<?> type = discordSrv.getClass();
            return Optional.of(install(owner, discordSrv, Class.forName(VANISH_HOOK, false, type.getClassLoader()), hidden));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            owner.getLogger().log(Level.WARNING, "DiscordSRV vanish presence hook is unavailable", failure);
            return Optional.empty();
        }
    }

    @SuppressWarnings({"unchecked", "PMD.UseProperClassLoader"})
    static DiscordSrvPresenceIntegration install(
            Plugin owner, Plugin discordSrv, Class<?> hookType, Predicate<UUID> hidden
    ) throws ReflectiveOperationException {
        Method leave = discordSrv.getClass().getMethod("sendLeaveMessage", Player.class, String.class);
        Set<Object> hooks = (Set<Object>) discordSrv.getClass().getMethod("getPluginHooks").invoke(discordSrv);
        Object hook = Proxy.newProxyInstance(hookType.getClassLoader(), new Class<?>[]{hookType},
                (proxy, method, args) -> invokeHook(owner, hidden, proxy, method, args));
        hooks.add(hook);
        return new DiscordSrvPresenceIntegration(discordSrv, hooks, hook, leave);
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals") // Proxy equality is reference identity.
    private static Object invokeHook(Plugin owner, Predicate<UUID> hidden, Object proxy, Method method,
            Object[] args) {
        return switch (method.getName()) {
            case "getPlugin" -> owner;
            case "isEnabled" -> owner.isEnabled();
            case "isVanished" -> isHiddenPlayer(args[0], hidden);
            case "hook" -> null;
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "EnthusiaStaff DiscordSRV vanish hook";
            default -> throw new UnsupportedOperationException(method.getName());
        };
    }

    private static boolean isHiddenPlayer(Object value, Predicate<UUID> hidden) {
        return value instanceof Player player && hidden.test(player.getUniqueId());
    }

    public void announceDeparture(Player player) {
        if (closed || !discordSrv.isEnabled()) {
            return;
        }
        try {
            // Use the configured DiscordSRV leave template and channel without firing a real quit event.
            sendLeaveMessage.invoke(discordSrv, player, player.getName() + " left the game");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            discordSrv.getLogger().log(Level.WARNING, "Could not send Discord vanish departure", failure);
        }
    }

    /** Uses the existing explicit staff channel mapping and DiscordSRV's public embed delivery API. */
    @SuppressWarnings("PMD.UseProperClassLoader") // DiscordSRV relocates its embed API in its plugin loader.
    public void announceStaffPresence(String description) {
        if (closed || !discordSrv.isEnabled()) {
            return;
        }
        try {
            Class<?> type = discordSrv.getClass();
            Map<?, ?> channels = (Map<?, ?>) type.getMethod("getChannels").invoke(discordSrv);
            if (!hasDedicatedStaffChannel(channels)) {
                return;
            }
            Method target = type.getMethod("getDestinationTextChannelForGameChannelName", String.class);
            Object channel = target.invoke(discordSrv, "staff");
            if (channel == null) {
                return;
            }
            ClassLoader loader = type.getClassLoader();
            Class<?> formatType = Class.forName("github.scarsz.discordsrv.objects.MessageFormat", false, loader);
            Object format = formatType.getConstructor().newInstance();
            formatType.getMethod("setTitle", String.class).invoke(format, "StaffChat");
            formatType.getMethod("setDescription", String.class).invoke(format, description);
            Method translate = type.getMethod("translateMessage", formatType, BiFunction.class);
            BiFunction<String, Boolean, String> literal = (text, escape) -> text;
            Object message = translate.invoke(null, format, literal);
            Class<?> util = Class.forName("github.scarsz.discordsrv.util.DiscordUtil", false, loader);
            util.getMethod("queueMessage", target.getReturnType(), translate.getReturnType(), boolean.class)
                    .invoke(null, channel, message, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            discordSrv.getLogger().log(Level.FINE, "Could not deliver private Discord staff presence", failure);
        }
    }

    static boolean hasDedicatedStaffChannel(Map<?, ?> channels) {
        Object configured = channels.get("staff");
        return configured instanceof String staffId && staffId.matches("[1-9][0-9]{16,19}")
                && channels.entrySet().stream().noneMatch(entry ->
                        !"staff".equals(entry.getKey()) && staffId.equals(entry.getValue()));
    }

    @Override
    public void close() {
        closed = true;
        hooks.remove(hook);
    }
}
