package net.enthusia.staff.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.papermc.paper.threadedregions.scheduler.EntityScheduler;
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class CommandResponseDispatcherTest {
    @Test
    void playerReplyWaitsForEntityOwnerAndChecksCurrentOnlineState() {
        var pending = new AtomicReference<Runnable>();
        var online = new AtomicBoolean(true);
        var delivered = new AtomicInteger();
        Plugin plugin = plugin(null);
        Player player = player(pending, online, plugin, true);
        new CommandResponseDispatcher(plugin).execute(player, delivered::incrementAndGet);
        assertNotNull(pending.get());
        assertEquals(0, delivered.get());
        pending.get().run();
        assertEquals(1, delivered.get());
    }

    @Test
    void disconnectedPlayerCannotReceiveQueuedReply() {
        var pending = new AtomicReference<Runnable>();
        var online = new AtomicBoolean(true);
        var delivered = new AtomicInteger();
        Plugin plugin = plugin(null);
        Player player = player(pending, online, plugin, true);
        new CommandResponseDispatcher(plugin).execute(player, delivered::incrementAndGet);
        assertNotNull(pending.get());
        online.set(false);
        pending.get().run();
        assertEquals(0, delivered.get());
    }

    @Test
    void rejectedEntitySchedulingNeverFallsBackToDirectOrGlobalDelivery() {
        var pending = new AtomicReference<Runnable>();
        var delivered = new AtomicInteger();
        Plugin plugin = plugin(null);
        Player player = player(pending, new AtomicBoolean(true), plugin, false);
        new CommandResponseDispatcher(plugin).execute(player, delivered::incrementAndGet);
        assertEquals(0, delivered.get());
    }

    @Test
    void consoleReplyWaitsForGlobalRegionScheduler() {
        var pending = new AtomicReference<Runnable>();
        var delivered = new AtomicInteger();
        GlobalRegionScheduler global = proxy(GlobalRegionScheduler.class, (self, method, args) -> {
            if ("execute".equals(method.getName())) {
                pending.set((Runnable) args[1]);
                return null;
            }
            throw new AssertionError(method.getName());
        });
        Server server = proxy(Server.class, (self, method, args) -> {
            if ("getGlobalRegionScheduler".equals(method.getName())) {
                return global;
            }
            throw new AssertionError(method.getName());
        });
        CommandSender console = proxy(CommandSender.class, (self, method, args) -> {
            throw new AssertionError(method.getName());
        });
        new CommandResponseDispatcher(plugin(server)).execute(console, delivered::incrementAndGet);
        assertNotNull(pending.get());
        assertEquals(0, delivered.get());
        pending.get().run();
        assertEquals(1, delivered.get());
    }

    private static Player player(AtomicReference<Runnable> pending, AtomicBoolean online,
                                 Plugin plugin, boolean accept) {
        EntityScheduler owner = proxy(EntityScheduler.class, (self, method, args) -> {
            if ("execute".equals(method.getName())) {
                assertSame(plugin, args[0]);
                assertEquals(1L, args[3]);
                if (accept) {
                    pending.set((Runnable) args[1]);
                }
                return accept;
            }
            throw new AssertionError(method.getName());
        });
        return proxy(Player.class, (self, method, args) -> switch (method.getName()) {
            case "getScheduler" -> owner;
            case "isOnline" -> online.get();
            default -> throw new AssertionError(method.getName());
        });
    }

    private static Plugin plugin(Server server) {
        return proxy(Plugin.class, (self, method, args) -> switch (method.getName()) {
            case "getServer" -> {
                if (server == null) {
                    throw new AssertionError("Player reply must not reach a global scheduler");
                }
                yield server;
            }
            case "getLogger" -> Logger.getLogger("CommandResponseDispatcherTest");
            default -> throw new AssertionError(method.getName());
        });
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(), new Class<?>[]{type}, handler));
    }
}
