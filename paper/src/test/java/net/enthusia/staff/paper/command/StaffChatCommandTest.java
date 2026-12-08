package net.enthusia.staff.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rosewood.rosechat.api.staff.BridgeRegistration;
import dev.rosewood.rosechat.api.staff.RoseChatStaffService;
import dev.rosewood.rosechat.api.staff.StaffChannelConfiguration;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.enthusia.staff.domain.OperationalMode;
import net.enthusia.staff.paper.api.StaffVisibilityService;
import net.enthusia.staff.paper.freeze.FreezeManager;
import net.enthusia.staff.paper.integration.RoseChatIntegration;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.enthusia.staff.paper.report.ChatContextBuffer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicesManager;
import org.junit.jupiter.api.Test;

class StaffChatCommandTest {
    private static final String STAFF_CHAT_LABEL = "staffchat";
    private static final String STAFF_CHANNEL = "staff";
    private static final UUID PLAYER_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Map<Class<?>, Object> PRIMITIVE_DEFAULTS = Map.of(
            boolean.class, false,
            byte.class, (byte) 0,
            short.class, (short) 0,
            int.class, 0,
            long.class, 0L,
            float.class, 0F,
            double.class, 0D,
            char.class, '\0'
    );

    @Test
    void permissionDenialStopsBeforeIntegrationLookup() {
        List<Object> messages = new ArrayList<>();
        AtomicInteger lookups = new AtomicInteger();
        Player player = player(false, messages);
        StaffChatCommand command = new StaffChatCommand(() -> {
            lookups.incrementAndGet();
            return null;
        });

        assertTrue(command.onCommand(player, null, STAFF_CHAT_LABEL, new String[0]));
        assertEquals(0, lookups.get());
        assertEquals(List.of(StaffMessageStyle.error(
                "You do not have permission to use staff chat."
        )), messages);
    }

    @Test
    void consoleSenderIsRejectedWithoutIntegrationLookup() {
        List<Object> messages = new ArrayList<>();
        AtomicInteger lookups = new AtomicInteger();
        CommandSender sender = sender(true, messages);
        StaffChatCommand command = new StaffChatCommand(() -> {
            lookups.incrementAndGet();
            return null;
        });

        assertTrue(command.onCommand(sender, null, STAFF_CHAT_LABEL, new String[0]));
        assertEquals(0, lookups.get());
        assertEquals(List.of(StaffMessageStyle.warning(
                "RoseChat channel state belongs to an online player."
        )), messages);
    }

    @Test
    void trailingArgumentsReturnUsageWithoutIntegrationLookup() {
        List<Object> messages = new ArrayList<>();
        AtomicInteger lookups = new AtomicInteger();
        Player player = player(true, messages);
        StaffChatCommand command = new StaffChatCommand(() -> {
            lookups.incrementAndGet();
            return null;
        });

        assertTrue(command.onCommand(player, null, "sc", new String[]{"extra"}));
        assertEquals(0, lookups.get());
        assertEquals(List.of(StaffMessageStyle.usage("Usage: /sc")), messages);
    }

    @Test
    void missingOrInactiveBridgeFailsClosed() {
        List<Object> missingMessages = new ArrayList<>();
        StaffChatCommand missing = new StaffChatCommand(() -> null);

        assertTrue(missing.onCommand(player(true, missingMessages), null, STAFF_CHAT_LABEL, new String[0]));
        assertEquals(List.of(StaffMessageStyle.warning(
                "RoseChat staff-channel integration is unavailable."
        )), missingMessages);

        List<Object> inactiveMessages = new ArrayList<>();
        RoseChatIntegration inactiveIntegration = integration(
                false,
                true,
                Optional.of(STAFF_CHANNEL),
                new AtomicReference<>()
        );
        StaffChatCommand inactive = new StaffChatCommand(() -> inactiveIntegration);

        assertTrue(inactive.onCommand(player(true, inactiveMessages), null, STAFF_CHAT_LABEL, new String[0]));
        assertEquals(List.of(StaffMessageStyle.warning(
                "RoseChat staff-channel integration is unavailable."
        )), inactiveMessages);
    }

    @Test
    void missingStaffChannelReportsConfigurationProblem() {
        List<Object> messages = new ArrayList<>();
        AtomicReference<UUID> toggledPlayer = new AtomicReference<>();
        RoseChatIntegration integration = integration(true, false, Optional.empty(), toggledPlayer);
        StaffChatCommand command = new StaffChatCommand(() -> integration);

        assertTrue(command.onCommand(player(true, messages), null, STAFF_CHAT_LABEL, new String[0]));
        assertEquals(PLAYER_ID, toggledPlayer.get());
        assertEquals(List.of(StaffMessageStyle.warning(
                "RoseChat has no configured staff channel."
        )), messages);
    }

    @Test
    void successfulToggleReportsTheCurrentChannel() {
        List<Object> messages = new ArrayList<>();
        AtomicReference<UUID> toggledPlayer = new AtomicReference<>();
        RoseChatIntegration integration = integration(true, true, Optional.of(STAFF_CHANNEL), toggledPlayer);
        StaffChatCommand command = new StaffChatCommand(() -> integration);

        assertTrue(command.onCommand(player(true, messages), null, STAFF_CHAT_LABEL, new String[0]));
        assertEquals(PLAYER_ID, toggledPlayer.get());
        assertEquals(List.of(
                Component.text("STAFF CHAT", TextColor.color(0xF2B66D), TextDecoration.BOLD)
                        .append(Component.text("  •  ", NamedTextColor.DARK_GRAY))
                        .append(Component.text("Now speaking in ", NamedTextColor.GRAY))
                        .append(Component.text(STAFF_CHANNEL, NamedTextColor.GREEN, TextDecoration.BOLD))
                        .append(Component.text("  •  ", NamedTextColor.DARK_GRAY))
                        .append(Component.text("/staffchat", TextColor.color(0xF2B66D)))
                        .append(Component.text(" to switch again", NamedTextColor.GRAY))
        ), messages);
    }

    @Test
    void frontierToggleUsesTheFrontierChatPalette() {
        List<Object> messages = new ArrayList<>();
        AtomicReference<UUID> toggledPlayer = new AtomicReference<>();
        RoseChatIntegration integration = integration(true, true, Optional.of(STAFF_CHANNEL), toggledPlayer);
        StaffChatCommand command = new StaffChatCommand(() -> integration, "FRONTIER");

        assertTrue(command.onCommand(player(true, messages), null, STAFF_CHAT_LABEL, new String[0]));
        assertEquals(PLAYER_ID, toggledPlayer.get());
        Component message = (Component) messages.getFirst();
        assertEquals(net.kyori.adventure.text.format.TextColor.color(0xE06B52), message.color());
        assertEquals(Component.text(" » ", net.kyori.adventure.text.format.TextColor.color(0xB5ACA0)),
                message.children().getFirst());
    }

    private static RoseChatIntegration integration(
            boolean active,
            boolean toggleResult,
            Optional<String> currentChannel,
            AtomicReference<UUID> toggledPlayer
    ) {
        BridgeRegistration registration = registration(active);
        RoseChatStaffService service = service(toggleResult, currentChannel, toggledPlayer, registration);
        RoseChatIntegration.Discovery discovery = RoseChatIntegration.discoverAndInstall(
                services(service),
                new StaffChannelConfiguration(STAFF_CHANNEL),
                () -> OperationalMode.ACTIVE,
                () -> null,
                new FreezeManager(null, Clock.systemUTC(), () -> null, null),
                visibility(),
                new ChatContextBuffer(Clock.systemUTC())
        );

        assertTrue(discovery.issue().isEmpty(), discovery.issue());
        return discovery.integration().orElseThrow();
    }

    private static BridgeRegistration registration(boolean active) {
        return (BridgeRegistration) Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(),
                new Class<?>[]{BridgeRegistration.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isActive" -> active;
                    case "close" -> null;
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    private static RoseChatStaffService service(
            boolean toggleResult,
            Optional<String> currentChannel,
            AtomicReference<UUID> toggledPlayer,
            BridgeRegistration registration
    ) {
        return (RoseChatStaffService) Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(),
                new Class<?>[]{RoseChatStaffService.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "toggleStaffChannel" -> {
                        toggledPlayer.set((UUID) arguments[0]);
                        yield toggleResult;
                    }
                    case "getCurrentChannel" -> currentChannel;
                    case "apiVersion" -> RoseChatStaffService.API_VERSION;
                    case "getBridgeOwner" -> Optional.empty();
                    case "installBridge" -> registration;
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    private static ServicesManager services(RoseChatStaffService service) {
        return (ServicesManager) Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(),
                new Class<?>[]{ServicesManager.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "load" -> service;
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    private static StaffVisibilityService visibility() {
        return new StaffVisibilityService() {
            @Override
            public boolean isVanished(UUID playerId) {
                return false;
            }

            @Override
            public boolean canSee(UUID viewerId, UUID targetId) {
                return true;
            }
        };
    }

    private static Player player(boolean allowed, List<Object> messages) {
        return (Player) Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "hasPermission" -> allowed;
                    case "getUniqueId" -> PLAYER_ID;
                    case "getName" -> "StaffChatTest";
                    case "sendMessage" -> {
                        messages.add(arguments[0]);
                        yield null;
                    }
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    private static CommandSender sender(boolean allowed, List<Object> messages) {
        return (CommandSender) Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(),
                new Class<?>[]{CommandSender.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "hasPermission" -> allowed;
                    case "getName" -> "StaffChatConsoleTest";
                    case "sendMessage" -> {
                        messages.add(arguments[0]);
                        yield null;
                    }
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    private static Object defaultValue(Class<?> type) {
        if (type == void.class || !type.isPrimitive()) {
            return null;
        }
        return PRIMITIVE_DEFAULTS.get(type);
    }
}
