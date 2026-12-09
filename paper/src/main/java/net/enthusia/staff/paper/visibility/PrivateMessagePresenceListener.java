package net.enthusia.staff.paper.visibility;

import com.destroystokyo.paper.event.brigadier.AsyncPlayerSendSuggestionsEvent;
import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import com.mojang.brigadier.suggestion.Suggestions;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Filters public player discovery and preserves the viewer policy for moderation commands. */
public final class PrivateMessagePresenceListener implements Listener {
    private static final int GUILD_INVITE_PARTS = 3;
    private static final int COMMAND_WITH_TARGET_PARTS = 2;
    private static final Pattern COMMAND_SEPARATOR = Pattern.compile("\\s+");
    private static final Set<String> COMMANDS = Set.of("msg", "message", "m", "pm", "whisper", "w", "tell", "t");
    private static final Set<String> GUILD_COMMANDS = Set.of("g", "guild");
    private static final Set<String> PLAYER_LIST_COMMANDS = Set.of("/list", "/minecraft:list");
    private static final Set<String> MODERATION_COMMANDS = Set.of(
            "alts", "case", "cheattester", "fakebase", "follow", "freeze", "history",
            "inspect", "inventory", "punish", "stafftools", "staffwho");
    private final Map<UUID, String> localNames = new ConcurrentHashMap<>();
    private final BiPredicate<UUID, UUID> canSee;
    private final BiPredicate<UUID, UUID> canSeePublicly;

    public PrivateMessagePresenceListener(JavaPlugin plugin, VanishManager vanish) {
        this.canSee = vanish::canSee;
        this.canSeePublicly = (viewer, target) -> viewer.equals(target) || !vanish.hiddenFromPublic(target);
        plugin.getServer().getOnlinePlayers().forEach(player -> localNames.put(player.getUniqueId(), player.getName()));
    }

    PrivateMessagePresenceListener(BiPredicate<UUID, UUID> canSee, Map<UUID, String> names) {
        this.canSee = canSee;
        this.canSeePublicly = canSee;
        localNames.putAll(names);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        localNames.put(event.getPlayer().getUniqueId(), event.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        localNames.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAsyncCompletion(AsyncTabCompleteEvent event) {
        if (event.isCommand() && event.getSender() instanceof Player player) {
            suggestions(player.getUniqueId(), event.getBuffer()).ifPresent(names -> {
                event.setCompletions(names);
                event.setHandled(true);
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCompletion(TabCompleteEvent event) {
        if (event.getSender() instanceof Player player) {
            suggestions(player.getUniqueId(), event.getBuffer()).ifPresent(event::setCompletions);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onOutgoingSuggestions(AsyncPlayerSendSuggestionsEvent event) {
        UUID viewer = event.getPlayer().getUniqueId();
        String[] parts = COMMAND_SEPARATOR.split(event.getBuffer(), 2);
        if (parts.length < 2 || !parts[0].startsWith("/")) {
            return;
        }
        Suggestions original = event.getSuggestions();
        boolean moderationCommand = isModerationCommand(parts[0]);
        var filtered = original.getList().stream().filter(suggestion -> moderationCommand
                ? !isHiddenSuggestion(viewer, suggestion.getText(), canSee)
                : !isHiddenSuggestion(viewer, suggestion.getText())).toList();
        if (filtered.size() != original.getList().size()) {
            event.setSuggestions(new Suggestions(original.getRange(), filtered));
        }
    }

    boolean isHiddenSuggestion(UUID viewer, String suggestion) {
        return isHiddenSuggestion(viewer, suggestion, canSeePublicly);
    }

    private boolean isHiddenSuggestion(UUID viewer, String suggestion, BiPredicate<UUID, UUID> visibility) {
        return localNames.entrySet().stream().anyMatch(entry ->
                (entry.getValue().equalsIgnoreCase(suggestion) || entry.getKey().toString().equalsIgnoreCase(suggestion))
                        && !visibility.test(viewer, entry.getKey()));
    }

    private static boolean isModerationCommand(String command) {
        String label = command.substring(1).toLowerCase(Locale.ROOT);
        return MODERATION_COMMANDS.contains(label) || (label.startsWith("enthusiastaff:")
                && MODERATION_COMMANDS.contains(label.substring("enthusiastaff:".length())));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String[] command = COMMAND_SEPARATOR.split(event.getMessage().strip());
        Player viewer = event.getPlayer();
        boolean withIds = command.length == 2 && command[1].equalsIgnoreCase("uuids");
        if (PLAYER_LIST_COMMANDS.contains(command[0].toLowerCase(Locale.ROOT))
                && (command.length == 1 || withIds) && viewer.hasPermission("minecraft.command.list")) {
            event.setCancelled(true);
            List<Component> players = localNames.entrySet().stream()
                    .filter(entry -> canSeePublicly.test(viewer.getUniqueId(), entry.getKey()))
                    .filter(entry -> {
                        Player target = viewer.getServer().getPlayer(entry.getKey());
                        return target != null && viewer.canSee(target);
                    })
                    .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                    .<Component>map(entry -> withIds
                            ? Component.translatable("commands.list.nameAndId",
                                    Component.text(entry.getValue()), Component.text(entry.getKey().toString()))
                            : Component.text(entry.getValue()))
                    .toList();
            viewer.sendMessage(Component.translatable("commands.list.players",
                    Component.text(players.size()), Component.text(viewer.getServer().getMaxPlayers()),
                    Component.join(JoinConfiguration.separator(Component.text(", ")), players)));
            return;
        }
        if (unavailableGuildInvite(event.getPlayer().getUniqueId(), event.getMessage())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text("That player is not available for guild invitations.", NamedTextColor.RED));
            return;
        }
        String[] parts = messageParts(event.getMessage());
        if (parts.length >= COMMAND_WITH_TARGET_PARTS && !parts[1].isEmpty() && !targetAllowed(event.getPlayer().getUniqueId(), parts[1])) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text(
                    "That player is not available for private messages on this server.", NamedTextColor.RED));
        }
    }

    Optional<List<String>> suggestions(UUID viewer, String buffer) {
        String[] parts = messageParts(buffer);
        if (parts.length == 0) {
            String[] guild = guildInviteParts(buffer);
            if (guild.length == GUILD_INVITE_PARTS) {
                parts = new String[]{guild[0], guild[2]};
            }
        }
        if (parts.length != COMMAND_WITH_TARGET_PARTS) {
            return Optional.empty();
        }
        String prefix = parts[1].toLowerCase(Locale.ROOT);
        return Optional.of(localNames.entrySet().stream()
                .filter(entry -> entry.getValue().toLowerCase(Locale.ROOT).startsWith(prefix))
                .filter(entry -> canSeePublicly.test(viewer, entry.getKey()))
                .map(Map.Entry::getValue).sorted(String.CASE_INSENSITIVE_ORDER).toList());
    }

    boolean targetAllowed(UUID viewer, String target) {
        return localNames.entrySet().stream().anyMatch(entry -> entry.getValue().equalsIgnoreCase(target)
                && canSeePublicly.test(viewer, entry.getKey()));
    }

    boolean unavailableGuildInvite(UUID viewer, String buffer) {
        String[] parts = guildInviteParts(buffer);
        return parts.length >= 3 && !parts[2].isEmpty() && !targetAllowed(viewer, parts[2]);
    }

    private static String[] guildInviteParts(String buffer) {
        if (!buffer.startsWith("/")) {
            return new String[0];
        }
        String[] parts = COMMAND_SEPARATOR.split(buffer.substring(1), -1);
        String command = parts[0].toLowerCase(Locale.ROOT);
        command = command.substring(command.lastIndexOf(':') + 1);
        return parts.length >= 3 && GUILD_COMMANDS.contains(command) && parts[1].equalsIgnoreCase("invite")
                ? parts : new String[0];
    }

    private static String[] messageParts(String buffer) {
        if (!buffer.startsWith("/")) {
            return new String[0];
        }
        String[] parts = COMMAND_SEPARATOR.split(buffer.substring(1), -1);
        String command = parts[0].toLowerCase(Locale.ROOT);
        command = command.substring(command.lastIndexOf(':') + 1);
        return parts.length >= COMMAND_WITH_TARGET_PARTS && COMMANDS.contains(command) ? parts : new String[0];
    }
}
