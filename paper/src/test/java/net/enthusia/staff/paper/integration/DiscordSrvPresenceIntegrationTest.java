package net.enthusia.staff.paper.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class DiscordSrvPresenceIntegrationTest {
    @Test
    void staffNoticeRequiresAnExplicitNonSharedDiscordChannel() {
        String staffChannel = "123456789012345678";
        assertTrue(DiscordSrvPresenceIntegration.hasDedicatedStaffChannel(Map.of(
                "staff", staffChannel, "global", "223456789012345678"
        )));
        assertFalse(DiscordSrvPresenceIntegration.hasDedicatedStaffChannel(Map.of("global", staffChannel)));
        assertFalse(DiscordSrvPresenceIntegration.hasDedicatedStaffChannel(Map.of(
                "staff", staffChannel, "global", staffChannel
        )));
        assertFalse(DiscordSrvPresenceIntegration.hasDedicatedStaffChannel(Map.of("staff", "invalid")));
    }
    @Test
    void providerUsesLiveVisibilityAndReceivesExactlyOneSyntheticDeparture() throws Exception {
        UUID staffId = UUID.randomUUID();
        AtomicBoolean vanished = new AtomicBoolean();
        AtomicBoolean ready = new AtomicBoolean();
        Set<Object> hooks = new HashSet<>();
        List<String> sent = new ArrayList<>();
        Player staff = stub(Player.class, (method, args) -> switch (method) {
            case "getUniqueId" -> staffId;
            case "getName" -> "ExampleStaff";
            default -> throw new AssertionError(method);
        });
        Plugin owner = stub(Plugin.class, (method, args) -> {
            throw new AssertionError(method);
        });
        DiscordProvider discord = stub(DiscordProvider.class, (method, args) -> switch (method) {
            case "getPluginHooks" -> hooks;
            case "isEnabled" -> true;
            case "sendLeaveMessage" -> {
                assertTrue(args[0] == staff);
                sent.add((String) args[1]);
                yield null;
            }
            default -> throw new AssertionError(method);
        });
        DiscordSrvPresenceIntegration view = DiscordSrvPresenceIntegration.install(owner, discord, VanishHook.class,
                id -> !ready.get() || (staffId.equals(id) && vanished.get()));
        try (view) {
            VanishHook hook = (VanishHook) hooks.iterator().next();
            assertTrue(hook.isVanished(staff), "do not disclose joins while loading saved vanish state");
            ready.set(true);
            assertFalse(hook.isVanished(staff));
            vanished.set(true);
            assertTrue(hook.isVanished(staff));
            assertTrue(sent.isEmpty(), "checking visibility for lifecycle events never sends a message");
            view.announceDeparture(staff);
            assertEquals(List.of("ExampleStaff left the game"), sent);
        }
        assertTrue(hooks.isEmpty());
        view.announceDeparture(staff);
        assertEquals(1, sent.size());
    }

    public interface VanishHook {
        boolean isVanished(Player player);
    }

    public interface DiscordProvider extends Plugin {
        Set<Object> getPluginHooks();
        void sendLeaveMessage(Player player, String message);
    }

    @SuppressWarnings("PMD.UseProperClassLoader")
    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> call) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> call.apply(method.getName(), args)));
    }
}
