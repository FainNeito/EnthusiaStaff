package net.enthusia.staff.paper.staff;

import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.enthusia.staff.paper.freeze.FreezeManager;
import net.enthusia.staff.paper.tester.CheatTesterManager;
import net.enthusia.staff.paper.visibility.VanishManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Dispatches authenticated staff-mode tools. Moderation actions deliberately reuse their command/service
 * paths so a hotbar click cannot bypass normal permissions, operational-mode checks, audit, or provider
 * availability behavior.
 */
public final class StaffToolDispatcher implements Listener, CommandExecutor, TabCompleter {
    private static final String FOLLOW = "follow";
    private static final int NO_ARGUMENTS = 0;
    private static final int ACTION_ARGUMENTS = 1;
    private static final int TARGET_ARGUMENTS = 2;
    private static final int MAX_FLIGHT_MULTIPLIER = 10;

    private final JavaPlugin plugin;
    private final StaffModeManager staffMode;
    private final CheatTesterManager cheatTester;
    private final StaffToolSettings settings;
    private final StaffToolCooldowns cooldowns;
    private final StaffToolRandomTeleportService randomTeleport;
    private final StaffToolSpectateFlow spectateFlow;
    private final StaffToolsMenuController menu;
    private final Map<StaffToolDefinition, ToolAction> actions;

    public StaffToolDispatcher(
            JavaPlugin plugin,
            Clock clock,
            String serverId,
            StaffModeManager staffMode,
            VanishManager vanish,
            FreezeManager freeze,
            CheatTesterManager cheatTester
    ) {
        this.plugin = java.util.Objects.requireNonNull(plugin, "plugin");
        this.staffMode = java.util.Objects.requireNonNull(staffMode, "staffMode");
        VanishManager checkedVanish = java.util.Objects.requireNonNull(vanish, "vanish");
        this.cheatTester = java.util.Objects.requireNonNull(cheatTester, "cheatTester");
        this.settings = StaffToolSettings.load(plugin.getConfig());
        this.cooldowns = new StaffToolCooldowns(java.util.Objects.requireNonNull(clock, "clock"));
        this.randomTeleport = new StaffToolRandomTeleportService(
                plugin,
                serverId,
                staffMode,
                checkedVanish,
                java.util.Objects.requireNonNull(freeze, "freeze"),
                settings
        );
        this.spectateFlow = createSpectateFlow(
                plugin,
                actor -> staffMode.authorizedForTool(actor, StaffToolDefinition.SPECTATE)
                        && actor.hasPermission(StaffToolDefinition.SPECTATE.permission()),
                checkedVanish::isVanished
        );
        this.menu = new StaffToolsMenuController(plugin, this, checkedVanish);
        this.actions = createActions();
    }

    static StaffToolSpectateFlow createSpectateFlow(
            Plugin plugin,
            Predicate<Player> actorAuthorized,
            Predicate<UUID> vanished
    ) {
        return new StaffToolSpectateFlow(plugin, actorAuthorized, vanished);
    }

    private Map<StaffToolDefinition, ToolAction> createActions() {
        EnumMap<StaffToolDefinition, ToolAction> configured = new EnumMap<>(StaffToolDefinition.class);
        configured.put(StaffToolDefinition.RANDOM_TELEPORT, (player, ignored) -> randomTeleport.begin(player));
        configured.put(
                StaffToolDefinition.PLAYER_INSPECTOR,
                (player, targetId) -> runTargetCommand(player, "enthusiastaff:inspect", targetId, null)
        );
        configured.put(
                StaffToolDefinition.FREEZE,
                (player, targetId) -> runTargetCommand(player, "freeze", targetId, "Staff-mode tool investigation")
        );
        configured.put(StaffToolDefinition.REPORTS, (player, ignored) -> runCommand(player, "reports"));
        configured.put(StaffToolDefinition.CHEAT_TESTER, (player, ignored) -> cheatTester.cycleSelection(player));
        configured.put(StaffToolDefinition.SPECTATE, spectateFlow::begin);
        configured.put(StaffToolDefinition.VANISH, (player, ignored) -> runCommand(player, "vanish"));
        configured.put(StaffToolDefinition.STAFF_CHAT, (player, ignored) -> runCommand(player, "staffchat"));
        configured.put(StaffToolDefinition.STAFF_TOOLS, (player, ignored) -> menu.open(player));
        return Map.copyOf(configured);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!isPrimaryToolClick(event)) {
            return;
        }
        Player player = event.getPlayer();
        // A staff tool must not hijack a chest/barrel/shulker right-click.
        // Normal rank-based container permissions still apply downstream.
        if (prefersContainerOpen(event.getAction(),
                event.getAction() == Action.RIGHT_CLICK_BLOCK
                        && StaffModeWorldInteractionListener.isContainer(event.getClickedBlock()))) {
            return;
        }
        StaffToolResolution resolution = resolveHeldTool(player);
        if (!resolution.tagged()) {
            return;
        }
        event.setCancelled(true);
        if (resolution.valid() && resolution.tool() == StaffToolDefinition.SPECTATE
                && event.getAction() == Action.RIGHT_CLICK_AIR && spectateFlow.stop(player)) {
            player.sendMessage(StaffMessageStyle.style(Component.text("Stopped following the player.", NamedTextColor.GREEN)));
            return;
        }
        if (resolution.valid()
                && resolution.tool() == StaffToolDefinition.STAFF_TOOLS
                && player.isSneaking()) {
            launch(player);
            return;
        }
        if (resolution.valid()
                && resolution.tool() == StaffToolDefinition.CHEAT_TESTER
                && player.isSneaking()) {
            dispatchCheatConfiguration(player, resolution.tool());
            return;
        }
        dispatchResolved(player, resolution, null);
    }

    static boolean prefersContainerOpen(Action action, boolean clickedContainer) {
        return action == Action.RIGHT_CLICK_BLOCK && clickedContainer;
    }

    private static boolean isPrimaryToolClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return false;
        }
        return event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        handleEntityInteraction(event.getPlayer(), event.getRightClicked(), event.getHand(), event::setCancelled);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player) || !(event.getEntity() instanceof Player target)) {
            return;
        }
        StaffToolResolution resolution = resolveHeldTool(player);
        if (!resolution.tagged()) {
            return;
        }
        event.setCancelled(true);
        if (!resolution.valid()) {
            player.sendMessage(StaffMessageStyle.style(Component.text(resolution.status().message(), NamedTextColor.RED)));
            return;
        }
        if (resolution.tool() != StaffToolDefinition.CHEAT_TESTER) {
            return;
        }
        dispatchCheatRun(player, target, resolution.tool());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFollowInput(PlayerInputEvent event) {
        if (event.getInput().isSneak()) {
            // A quick tap can start and end between camera monitor ticks.
            spectateFlow.stopCamera(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        spectateFlow.restorePersistedPreviousMode(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        spectateFlow.stop(event.getPlayer());
        randomTeleport.forget(event.getPlayer().getUniqueId());
        cooldowns.clear(event.getPlayer().getUniqueId());
    }

    private void handleEntityInteraction(
            Player player,
            Entity clicked,
            EquipmentSlot hand,
            Consumer<Boolean> cancellation
    ) {
        if (hand != EquipmentSlot.HAND) {
            return;
        }
        StaffToolResolution resolution = resolveHeldTool(player);
        if (!resolution.tagged()) {
            return;
        }
        cancellation.accept(true);
        if (resolution.valid()
                && resolution.tool() == StaffToolDefinition.STAFF_TOOLS
                && player.isSneaking()) {
            launch(player);
            return;
        }
        if (resolution.valid()
                && resolution.tool() == StaffToolDefinition.CHEAT_TESTER
                && player.isSneaking()) {
            dispatchCheatConfiguration(player, resolution.tool());
            return;
        }
        Player target = clicked instanceof Player other ? other : null;
        dispatchResolved(player, resolution, target);
    }

    private StaffToolResolution resolveHeldTool(Player player) {
        ItemStack held = player.getInventory().getItemInMainHand();
        return staffMode.resolveTool(player, held, player.getInventory().getHeldItemSlot());
    }

    private void dispatchResolved(Player player, StaffToolResolution resolution, Player target) {
        if (!resolution.valid()) {
            player.sendMessage(StaffMessageStyle.style(Component.text(resolution.status().message(), NamedTextColor.RED)));
            return;
        }
        dispatch(player, resolution.tool(), target == null ? null : target.getUniqueId());
    }

    private void dispatch(Player player, StaffToolDefinition tool, UUID targetId) {
        dispatch(player, tool, targetId, false);
    }

    private void dispatch(Player player, StaffToolDefinition tool, UUID targetId, boolean cameraFollow) {
        if (!hasToolAuthority(player, tool) || !hasValidTarget(player, tool, targetId)) {
            return;
        }
        if (!acquireCooldown(player, tool)) {
            return;
        }
        ToolAction action = actions.get(tool);
        if (action == null) {
            player.sendMessage(StaffMessageStyle.style(Component.text("That staff tool is unavailable on this runtime.", NamedTextColor.RED)));
            return;
        }
        if (cameraFollow) {
            spectateFlow.beginFollow(player, targetId);
        } else {
            action.execute(player, targetId);
        }
        auditToolInvocation(player, tool, targetId != null);
    }

    void dispatchFromMenu(Player player, StaffToolDefinition tool, UUID targetId) {
        dispatch(player, tool, targetId);
    }

    boolean menuAuthorized(Player player) {
        return menuToolAvailable(player, StaffToolDefinition.STAFF_TOOLS);
    }

    boolean menuToolAvailable(Player player, StaffToolDefinition tool) {
        return player != null
                && tool != null
                && staffMode.authorizedForTool(player, tool)
                && player.hasPermission(tool.permission());
    }

    List<StaffToolDefinition> availableMenuTools(Player player) {
        if (!menuAuthorized(player)) {
            return List.of();
        }
        return java.util.Arrays.stream(StaffToolDefinition.values())
                .filter(tool -> tool != StaffToolDefinition.STAFF_TOOLS)
                .filter(tool -> menuToolAvailable(player, tool))
                .toList();
    }

    public Listener menuListener() {
        return menu;
    }

    void exitStaffMode(Player player) {
        runCommand(player, "staff");
    }

    /** Fast movement from the existing dashboard item; keeps the nine protected hotbar slots intact. */
    void launch(Player player) {
        if (!hasToolAuthority(player, StaffToolDefinition.STAFF_TOOLS)) {
            return;
        }
        // Prevent accidental repeated propulsion and keep the movement server-authoritative.
        if (!cooldowns.acquire(player.getUniqueId(), StaffToolDefinition.STAFF_TOOLS,
                java.time.Duration.ofMillis(350)).allowed()) {
            return;
        }
        org.bukkit.util.Vector direction = player.getEyeLocation().getDirection();
        if (direction.lengthSquared() < 0.0001) {
            return;
        }
        org.bukkit.util.Vector velocity = direction.normalize().multiply(2.8);
        velocity.setY(Math.max(0.25, velocity.getY() + 0.25));
        player.setVelocity(velocity);
        staffMode.logStaffAction(player, "staff-launch", "Staff dashboard movement boost");
    }

    void dispatchInvestigationAction(Player player, InvestigationMenuAction action, String target) {
        if (!menuAuthorized(player) || !menuToolAvailable(player, StaffToolDefinition.PLAYER_INSPECTOR)
                || !player.hasPermission(action.permission())) {
            player.closeInventory();
            return;
        }
        player.closeInventory();
        runCommand(player, action.command(target));
        auditToolInvocation(player, StaffToolDefinition.PLAYER_INSPECTOR, target != null && !target.isBlank());
    }

    void showMenuHelp(Player player) {
        if (!menuAuthorized(player)) {
            return;
        }
        player.sendMessage(StaffMessageStyle.style("Staff Dashboard — /stafftools opens the menu; /staff leaves Staff Mode."));
        for (StaffToolDefinition tool : availableMenuTools(player)) {
            player.sendMessage(StaffMessageStyle.style(tool.displayName() + ": " + tool.description()));
        }
        if (menuToolAvailable(player, StaffToolDefinition.PLAYER_INSPECTOR)) {
            showInvestigationHelp(player, "<player>");
        }
    }

    void showInvestigationHelp(Player player, String target) {
        if (!menuAuthorized(player) || !menuToolAvailable(player, StaffToolDefinition.PLAYER_INSPECTOR)) {
            return;
        }
        for (InvestigationMenuAction action : InvestigationMenuAction.available(player::hasPermission)) {
            player.sendMessage(StaffMessageStyle.style('/' + action.command(target) + " — " + action.description()));
        }
    }

    private void dispatchCheatConfiguration(Player player, StaffToolDefinition tool) {
        if (!hasToolAuthority(player, tool) || !acquireCooldown(player, tool)) {
            return;
        }
        cheatTester.showConfiguration(player);
        auditToolInvocation(player, tool, false);
    }

    private void dispatchCheatRun(Player player, Player target, StaffToolDefinition tool) {
        if (!hasToolAuthority(player, tool)) {
            return;
        }
        if (target.getUniqueId().equals(player.getUniqueId())) {
            player.sendMessage(StaffMessageStyle.style(Component.text("Cheat Tester cannot target yourself.", NamedTextColor.RED)));
            return;
        }
        if (!acquireCooldown(player, tool)) {
            return;
        }
        cheatTester.runSelected(player, target);
        auditToolInvocation(player, tool, true);
    }

    // This audit means an authorized tool handler was invoked, not that an
    // asynchronous command, teleport or downstream target operation succeeded.
    // Never include command arguments, target names/IDs or private case details.
    private void auditToolInvocation(Player actor, StaffToolDefinition tool, boolean targetSupplied) {
        staffMode.logStaffAction(actor, "staff-tool-invoked", toolInvocationDetail(tool, targetSupplied));
    }

    static String toolInvocationDetail(StaffToolDefinition tool, boolean targetSupplied) {
        return "tool=" + java.util.Objects.requireNonNull(tool, "tool").name()
                + " target=" + (targetSupplied ? "supplied" : "none");
    }

    private boolean hasToolAuthority(Player player, StaffToolDefinition tool) {
        if (!staffMode.authorizedForTool(player, tool)) {
            player.sendMessage(StaffMessageStyle.style(Component.text(
                    "That staff tool is no longer authorized for your active staff session.",
                    NamedTextColor.RED
            )));
            return false;
        }
        if (player.hasPermission(tool.permission())) {
            return true;
        }
        player.sendMessage(StaffMessageStyle.style(Component.text(
                "You do not have permission to use " + tool.displayName() + '.',
                NamedTextColor.RED
        )));
        return false;
    }

    private static boolean hasValidTarget(Player player, StaffToolDefinition tool, UUID targetId) {
        if (!tool.targetRequired()) {
            return true;
        }
        if (targetId == null) {
            player.sendMessage(StaffMessageStyle.style(Component.text(
                    "Right-click a player with " + tool.displayName() + " or use the documented command fallback.",
                    NamedTextColor.YELLOW
            )));
            return false;
        }
        if (!targetId.equals(player.getUniqueId())) {
            return true;
        }
        player.sendMessage(StaffMessageStyle.style(Component.text("That staff tool cannot target yourself.", NamedTextColor.RED)));
        return false;
    }

    private boolean acquireCooldown(Player player, StaffToolDefinition tool) {
        StaffToolCooldowns.Result result = cooldowns.acquire(
                player.getUniqueId(),
                tool,
                settings.cooldownFor(tool)
        );
        if (result.allowed()) {
            return true;
        }
        player.sendMessage(StaffMessageStyle.style(Component.text(
                "That staff tool is cooling down for about " + result.remainingMillis() + " ms.",
                NamedTextColor.YELLOW
        )));
        return false;
    }

    private void runTargetCommand(Player actor, String command, UUID targetId, String suffix) {
        UUID actorId = actor.getUniqueId();
        onEntity(targetId, target -> {
            StringBuilder built = new StringBuilder(command).append(' ').append(target.getName());
            appendSuffix(built, suffix);
            onEntity(actorId, current -> runCommand(current, built.toString()));
        }, () -> message(actorId, "That player is no longer online."));
    }

    private static void appendSuffix(StringBuilder command, String suffix) {
        if (suffix != null && !suffix.isBlank()) {
            command.append(' ').append(suffix);
        }
    }

    private void runCommand(Player player, String commandLine) {
        if (!player.performCommand(ownedCommand(commandLine))) {
            player.sendMessage(StaffMessageStyle.style(Component.text(
                    "That staff action is unavailable on this backend. Use /estaff verify and the command fallback.",
                    NamedTextColor.RED
            )));
        }
    }

    static String ownedCommand(String commandLine) {
        return "enthusiastaff:" + commandLine;
    }

    private void beginNamedFollowOrSpectate(UUID actorId, String targetName, boolean cameraFollow) {
        plugin.getServer().getGlobalRegionScheduler().execute(plugin, () -> {
            UUID targetId = findOnlinePlayerId(targetName);
            if (targetId == null) {
                message(actorId, "That player is not online on this backend.");
                return;
            }
            onEntity(actorId, actor -> dispatch(actor, StaffToolDefinition.SPECTATE, targetId, cameraFollow));
        });
    }

    private UUID findOnlinePlayerId(String targetName) {
        return plugin.getServer().getOnlinePlayers().stream()
                .filter(player -> player.getName().equalsIgnoreCase(targetName))
                .map(Player::getUniqueId)
                .findFirst()
                .orElse(null);
    }

    public void openTextMenu(Player player) {
        menu.open(player);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] arguments) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(StaffMessageStyle.style("Staff tools require an in-game staff session."));
            return true;
        }
        handlePlayerCommand(player, label, arguments, command.getName().equalsIgnoreCase(FOLLOW));
        return true;
    }

    private void handlePlayerCommand(Player player, String label, String[] arguments, boolean standaloneFollow) {
        if (!staffMode.authorityActiveOrUnrestricted(player.getUniqueId())) {
            player.sendMessage(StaffMessageStyle.style(Component.text("Enter staff mode before using /" + label + '.')));
            return;
        }
        if (standaloneFollow) {
            handleStandaloneFollow(player, label, arguments);
            return;
        }
        switch (arguments.length) {
            case NO_ARGUMENTS -> dispatch(player, StaffToolDefinition.STAFF_TOOLS, null);
            case ACTION_ARGUMENTS -> handleToolAction(player, label, arguments[0]);
            case TARGET_ARGUMENTS -> handleToolTarget(player, label, arguments[0], arguments[1]);
            default -> showToolUsage(player, label);
        }
    }

    private void handleStandaloneFollow(Player player, String label, String[] arguments) {
        if (arguments.length == ACTION_ARGUMENTS) {
            beginNamedFollowOrSpectate(player.getUniqueId(), arguments[0], true);
        } else {
            player.sendMessage(StaffMessageStyle.usage("Usage: /" + label + " <player>"));
        }
    }

    private void handleToolAction(Player player, String label, String action) {
        switch (action.toLowerCase(Locale.ROOT)) {
            case "help" -> showMenuHelp(player);
            case "random" -> dispatch(player, StaffToolDefinition.RANDOM_TELEPORT, null);
            case "launch" -> launch(player);
            case "spectator" -> onEntity(player.getUniqueId(), this::toggleSpectator);
            default -> showToolUsage(player, label);
        }
    }

    private void handleToolTarget(Player player, String label, String action, String target) {
        switch (action.toLowerCase(Locale.ROOT)) {
            case FOLLOW -> beginNamedFollowOrSpectate(player.getUniqueId(), target, true);
            case "spectate" -> beginNamedFollowOrSpectate(player.getUniqueId(), target, false);
            case "flyspeed" -> onEntity(player.getUniqueId(), current -> setFlightSpeed(current, target));
            default -> showToolUsage(player, label);
        }
    }

    private void toggleSpectator(Player player) {
        if (!staffMode.toggleSpectator(player)) {
            player.sendMessage(StaffMessageStyle.warning(
                    "Spectator mode requires an active Staff Mode session and permission to spectate."));
        }
    }

    private void showToolUsage(Player player, String label) {
        player.sendMessage(StaffMessageStyle.style(Component.text(
                "Usage: /" + label + " [help | random | launch | spectator | follow <player> | spectate <player> | flyspeed <1-10>]"
        )));
    }

    private void setFlightSpeed(Player player, String value) {
        if (!staffMode.authorityActive(player.getUniqueId())
                || !staffMode.authorizedForTool(player, StaffToolDefinition.SPECTATE)
                || !player.hasPermission(StaffToolDefinition.SPECTATE.permission())
                || !player.getAllowFlight()) {
            player.sendMessage(StaffMessageStyle.style("Flight speed requires Staff Mode, flight, and permission to spectate."));
            return;
        }
        int multiplier = flightMultiplier(value);
        if (multiplier == 0) {
            player.sendMessage(StaffMessageStyle.style("Use /stafftools flyspeed <1-10>. Use 1 for normal flight."));
            return;
        }
        player.setFlySpeed(multiplier / 10.0f);
        player.sendMessage(StaffMessageStyle.style("Staff flight speed set to " + multiplier + "x."));
    }

    static int flightMultiplier(String value) {
        try {
            int multiplier = Integer.parseInt(value);
            return multiplier >= 1 && multiplier <= MAX_FLIGHT_MULTIPLIER ? multiplier : 0;
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] arguments
    ) {
        if (!(sender instanceof Player player)
                || !staffMode.authorityActiveOrUnrestricted(player.getUniqueId())) {
            return List.of();
        }
        if (arguments.length != ACTION_ARGUMENTS) {
            return List.of();
        }
        String prefix = arguments[0].toLowerCase(Locale.ROOT);
        return List.of("help", "random", "launch", "spectator", "spectate", FOLLOW, "flyspeed").stream()
                .filter(value -> value.startsWith(prefix))
                .toList();
    }

    private void onEntity(UUID playerId, Consumer<Player> operation) {
        onEntity(playerId, operation, () -> {
        });
    }

    private void onEntity(UUID playerId, Consumer<Player> operation, Runnable retired) {
        plugin.getServer().getGlobalRegionScheduler().execute(plugin, () -> {
            Player player = plugin.getServer().getPlayer(playerId);
            if (player == null) {
                retired.run();
                return;
            }
            boolean scheduled = player.getScheduler().execute(
                    plugin,
                    () -> operation.accept(player),
                    retired,
                    1L
            );
            if (!scheduled) {
                retired.run();
            }
        });
    }

    private void message(UUID playerId, String text) {
        onEntity(playerId, player -> player.sendMessage(StaffMessageStyle.style(Component.text(text))));
    }

    @FunctionalInterface
    private interface ToolAction {
        void execute(Player player, UUID targetId);
    }
}
