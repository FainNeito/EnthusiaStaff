package net.enthusia.staff.paper.tester;

import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.enthusia.staff.domain.ports.FakeBaseAuditStore;
import net.enthusia.staff.domain.tester.FakeBaseAuditAction;
import net.enthusia.staff.domain.tester.FakeBaseAuditEvent;
import net.enthusia.staff.paper.staff.StaffModeManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Bounded client-only fake-base runtime. This class never writes a world block. */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.NPathComplexity"})
public final class FakeBaseManager implements Listener, AutoCloseable {
    static final String PERMISSION = "enthusiastaff.cheattester.fake-base";
    static final String MANAGE_ANY_PERMISSION = "enthusiastaff.cheattester.fake-base.manage-any";
    static final Duration LIFETIME = Duration.ofMinutes(5);
    static final Duration WARNING_LEAD = Duration.ofMinutes(1);
    static final double MAX_DISTANCE = 48.0D;
    static final int MAX_ACTIVE_GLOBAL = 8;
    static final int MAX_ACTIVE_PER_STAFF = 2;

    private final JavaPlugin plugin;
    private final Clock clock;
    private final StaffModeManager staffMode;
    private final FakeBaseSchematicLibrary schematics;
    private final Set<UUID> loadingSchematics = ConcurrentHashMap.newKeySet();
    private final FakeBasePlacementPlanner planner = new FakeBasePlacementPlanner();
    private final FakeBaseRenderer renderer;
    private final FakeBaseAuditWriter audits;
    private final FakeProbeVisit visits;
    private final FoliaPlayerHandoff handoff;
    private final Map<UUID, FakeBaseOperation> activeByTarget = new ConcurrentHashMap<>();
    private final Object registryLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean();

    public FakeBaseManager(
            JavaPlugin plugin, Clock clock, String serverId, StaffModeManager staffMode,
            Supplier<FakeBaseAuditStore> auditStore, ExecutorService workers
    ) {
        this.plugin = java.util.Objects.requireNonNull(plugin, "plugin");
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.staffMode = java.util.Objects.requireNonNull(staffMode, "staffMode");
        this.renderer = new FakeBaseRenderer(plugin);
        this.schematics = new FakeBaseSchematicLibrary(plugin.getDataFolder().toPath().resolve("schematics"));
        this.audits = new FakeBaseAuditWriter(plugin, clock, serverId, auditStore, workers);
        this.handoff = new FoliaPlayerHandoff(plugin);
        this.visits = new FakeProbeVisit(plugin, staffMode, this::availableForVisit, this::recordAlertVisit);
    }

    boolean authorized(Player staff) {
        return staff != null && !closed.get() && staffMode.authorityActiveOrUnrestricted(staff.getUniqueId()) && staff.hasPermission(PERMISSION);
    }

    void create(Player staff, Player target) {
        create(staff, target, FakeBaseTemplate.standard());
    }

    void createSchematic(Player staff, Player target, String name) {
        if (!validCreateTarget(staff, target) || !creationAvailable(staff, target.getUniqueId())) {
            return;
        }
        UUID staffId = staff.getUniqueId();
        if (!loadingSchematics.add(staffId)) {
            message(staffId, Component.text("Your previous schematic is still loading.", NamedTextColor.YELLOW));
            return;
        }
        if (!audits.submit(() -> loadSchematic(staff, target, name))) {
            loadingSchematics.remove(staffId);
            message(staffId, Component.text("Schematic loading is unavailable.", NamedTextColor.RED));
        }
    }

    private void loadSchematic(Player originalStaff, Player target, String name) {
        UUID staffId = originalStaff.getUniqueId();
        try {
            FakeBaseTemplate template = schematics.load(name);
            onEntity(staffId, staff -> {
                if (staff == originalStaff) {
                    createLoadedSchematic(staff, target, template);
                }
            });
        } catch (IllegalArgumentException exception) {
            message(staffId, Component.text(exception.getMessage(), NamedTextColor.RED));
        } catch (IOException | RuntimeException exception) {
            plugin.getLogger().log(Level.FINE, "Fake-base schematic could not be read", exception);
            message(staffId, Component.text("Schematic could not be read. Check its format and size.", NamedTextColor.RED));
        } finally {
            loadingSchematics.remove(staffId);
        }
    }

    private void createLoadedSchematic(Player staff, Player target, FakeBaseTemplate template) {
        if (!authorized(staff)) {
            return;
        }
        try {
            template.validateStates();
        } catch (IllegalArgumentException exception) {
            staff.sendMessage(StaffMessageStyle.style(Component.text(
                    "The schematic contains a block state this server doesn't support.", NamedTextColor.RED)));
            return;
        }
        create(staff, target, template);
    }

    void create(Player staff, Player target, FakeBaseTemplate template) {
        if (!validCreateTarget(staff, target)) {
            return;
        }
        UUID staffId = staff.getUniqueId();
        if (!creationAvailable(staff, target.getUniqueId())) {
            return;
        }
        boolean scheduled = target.getScheduler().execute(
                plugin,
                () -> prepareCreate(staffId, target, template),
                () -> message(staffId, Component.text("Target retired before fake-base preparation.")),
                1L
        );
        if (!scheduled) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("Target could not be scheduled for fake-base preparation.", NamedTextColor.RED)));
        }
    }

    private boolean validCreateTarget(Player staff, Player target) {
        return authorized(staff) && target != null && target.isOnline()
                && !staff.getUniqueId().equals(target.getUniqueId());
    }

    private boolean creationAvailable(Player staff, UUID targetId) {
        if (audits.loadedStore() == null) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("Fake-base audit storage is unavailable; nothing was shown.", NamedTextColor.RED)));
            return false;
        }
        if (activeByTarget.containsKey(targetId)) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("That player already has an active visual probe.", NamedTextColor.RED)));
            return false;
        }
        if (atConcurrencyLimit(staff.getUniqueId())) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("The bounded fake-base concurrency limit is reached.", NamedTextColor.RED)));
            return false;
        }
        return true;
    }

    private boolean atConcurrencyLimit(UUID staffId) {
        return activeByTarget.size() >= MAX_ACTIVE_GLOBAL || activeForStaff(staffId) >= MAX_ACTIVE_PER_STAFF;
    }

    void extend(Player staff, Player target) {
        FakeBaseOperation operation = controllable(staff, target);
        if (operation == null) {
            return;
        }
        UUID staffId = staff.getUniqueId();
        String targetName = target.getName();
        auditThen(operation, staffId, FakeBaseAuditAction.EXTENDED, "ACCEPTED", "STAFF_EXTEND", () ->
                onEntity(staffId, currentStaff -> commitExtend(currentStaff, operation, targetName)));
    }

    private void commitExtend(Player staff, FakeBaseOperation operation, String targetName) {
        if (!canControl(staff, operation) || !current(operation)) {
            return;
        }
        if (operation.extend(clock.instant(), LIFETIME)) {
            audits.recordBestEffort(audits.event(operation.operationId, staff.getUniqueId(), operation.targetId,
                    FakeBaseAuditAction.EXTENDED, "COMMITTED", "STAFF_EXTEND"));
            staff.sendMessage(FakeBasePresentation.controls(
                    operation.template.label() + " extended for 5 minutes.", targetName, NamedTextColor.GREEN, operation.template.ore() == null));
        }
    }

    void teleport(Player staff, Player target) {
        FakeBaseOperation operation = controllable(staff, target);
        if (operation == null) {
            return;
        }
        if (operation.template.ore() != null) {
            message(staff.getUniqueId(), Component.text(
                    "Ore decoys are buried. Use Staff Mode spectator tools to observe the player.", NamedTextColor.YELLOW));
            return;
        }
        UUID staffId = staff.getUniqueId();
        auditThen(operation, staffId, FakeBaseAuditAction.TELEPORTED, "ACCEPTED", "STAFF_TELEPORT",
                () -> onEntity(staffId, current -> teleportViewer(current, operation)));
    }

    void clear(Player staff, Player target) {
        FakeBaseOperation operation = controllable(staff, target);
        if (operation != null) {
            closeOperation(operation, staff.getUniqueId(), "STAFF_CLEAR");
        }
    }

    List<String> statusLines(Player staff) {
        if (!authorized(staff)) {
            return List.of();
        }
        boolean includeAll = staff.hasPermission(MANAGE_ANY_PERMISSION);
        java.time.Instant now = clock.instant();
        return activeByTarget.values().stream()
                .filter(FakeBaseOperation::open)
                .filter(operation -> includeAll || operation.staffId.equals(staff.getUniqueId()))
                .map(operation -> operation.targetName + " | " + operation.template.label()
                        + " | " + operation.remainingSeconds(now) + "s remaining")
                .sorted()
                .toList();
    }

    private void prepareCreate(UUID staffId, Player target, FakeBaseTemplate template) {
        if (closed.get() || !target.isOnline() || !staffMode.authorityActiveOrUnrestricted(staffId)) {
            return;
        }
        World world = target.getWorld();
        var placement = planner.find(
                target.getLocation().getBlockX(), target.getLocation().getBlockY(), target.getLocation().getBlockZ(),
                new FakeBaseWorldBlockView(world), template
        );
        if (placement.isEmpty()) {
            rejectNoSafePlacement(staffId, target.getUniqueId());
            return;
        }
        FakeBaseOperation operation = new FakeBaseOperation(
                UUID.randomUUID(), staffId, target.getUniqueId(), world.getUID(), placement.orElseThrow(), clock.instant(), LIFETIME,
                template, target.getName()
        );
        if (!register(operation)) {
            message(staffId, Component.text("Fake-base target or concurrency limit is already occupied.", NamedTextColor.RED));
            return;
        }
        auditThen(operation, staffId, FakeBaseAuditAction.CREATED, "ACCEPTED", template.auditCreateReason(), () ->
                onEntity(staffId, currentStaff -> continueCreate(currentStaff, operation)));
    }

    private void rejectNoSafePlacement(UUID staffId, UUID targetId) {
        audits.recordBestEffort(audits.event(UUID.randomUUID(), staffId, targetId,
                FakeBaseAuditAction.CREATE_REJECTED, "REJECTED", "NO_SAFE_PLACEMENT"));
        message(staffId, Component.text(
                "No loaded, conflict-free placement exists near that player.", NamedTextColor.RED));
    }

    private void continueCreate(Player staff, FakeBaseOperation operation) {
        if (!authorized(staff) || !current(operation)) {
            closeOperation(operation, operation.staffId, "CONTROLLER_UNAUTHORIZED");
            return;
        }
        onEntity(operation.targetId, currentTarget -> activate(currentTarget, operation));
    }

    private boolean register(FakeBaseOperation operation) {
        synchronized (registryLock) {
            if (closed.get() || activeByTarget.containsKey(operation.targetId)
                    || activeByTarget.size() >= MAX_ACTIVE_GLOBAL
                    || activeForStaff(operation.staffId) >= MAX_ACTIVE_PER_STAFF) {
                return false;
            }
            activeByTarget.put(operation.targetId, operation);
            return true;
        }
    }

    private void activate(Player target, FakeBaseOperation operation) {
        String unavailableReason = activationUnavailableReason(target, operation);
        if (unavailableReason != null) {
            closeOperation(operation, operation.staffId, unavailableReason);
            return;
        }
        if (!targetStillInAnchorChunk(target, operation)) {
            rejectBeforeRender(operation, "TARGET_MOVED_CHUNK",
                    "Target changed region before rendering; fake base was cancelled safely.");
            return;
        }
        Location position = target.getLocation();
        if (!FakeBasePlacementPlanner.avoidsPlayer(operation.anchor, operation.template,
                position.getBlockX(), position.getBlockY(), position.getBlockZ())
                || !planner.safe(operation.anchor, new FakeBaseWorldBlockView(target.getWorld()), operation.template)) {
            rejectBeforeRender(operation, "PLACEMENT_CHANGED",
                    "Real blocks changed before rendering; fake base was cancelled safely.");
            return;
        }
        if (!renderTarget(target, operation) || !startLifecycle(target, operation) || !current(operation)) {
            return;
        }
        operation.markDisplayed();
        outlineForStaff(operation);
        message(operation.staffId, FakeBasePresentation.controls(
                operation.template.label() + " shown to " + target.getName() + " for 5 minutes.", target.getName(),
                StaffMessageStyle.THEME_COPPER, operation.template.ore() == null));
    }

    private String activationUnavailableReason(Player target, FakeBaseOperation operation) {
        if (!current(operation)) {
            return "OPERATION_CLOSED";
        }
        if (!target.isOnline() || !target.getWorld().getUID().equals(operation.worldId)
                || !staffMode.authorityActiveOrUnrestricted(operation.staffId)) {
            return "TARGET_OR_CONTROLLER_UNAVAILABLE";
        }
        return null;
    }

    private static boolean targetStillInAnchorChunk(Player target, FakeBaseOperation operation) {
        Location targetLocation = target.getLocation();
        return (targetLocation.getBlockX() >> 4) == operation.anchor.chunkX()
                && (targetLocation.getBlockZ() >> 4) == operation.anchor.chunkZ();
    }

    private boolean renderTarget(Player target, FakeBaseOperation operation) {
        UUID targetId = target.getUniqueId();
        if (!operation.addViewerIfOpen(targetId)) {
            return false;
        }
        if (!renderer.show(target, operation.worldId, operation.anchor, operation.template)) {
            audits.recordBestEffort(audits.event(operation.operationId, operation.staffId, operation.targetId,
                    FakeBaseAuditAction.CREATE_REJECTED, "REJECTED", "RENDER_FAILED"));
            closeOperation(operation, operation.staffId, "RENDER_FAILED");
            message(operation.staffId, Component.text(
                    "Virtual fake-base rendering failed; the operation was cleared safely.", NamedTextColor.RED));
            return false;
        }
        if (!operation.retainViewerAfterRender(targetId)) {
            renderer.clear(target, operation.worldId, operation.anchor, operation.template);
            return false;
        }
        audits.recordBestEffort(audits.event(operation.operationId, operation.staffId, operation.targetId,
                FakeBaseAuditAction.CREATED, "COMMITTED", "VIRTUAL_RENDERED"));
        return true;
    }

    private boolean startLifecycle(Player target, FakeBaseOperation operation) {
        ScheduledTask lifecycleTask;
        try {
            lifecycleTask = target.getScheduler().runAtFixedRate(
                    plugin, ignored -> tick(target, operation),
                    () -> closeOperation(operation, operation.staffId, "TARGET_RETIRED"), 20L, 20L);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Fake-base lifecycle scheduler failed after render", exception);
            closeOperation(operation, operation.staffId, "LIFECYCLE_SCHEDULER_FAILED");
            return false;
        }
        if (lifecycleTask == null) {
            closeOperation(operation, operation.staffId, "LIFECYCLE_SCHEDULER_RETIRED");
            return false;
        }
        operation.setLifecycleTask(lifecycleTask);
        return current(operation);
    }

    private void rejectBeforeRender(FakeBaseOperation operation, String reason, String staffMessage) {
        audits.recordBestEffort(audits.event(operation.operationId, operation.staffId, operation.targetId,
                FakeBaseAuditAction.CREATE_REJECTED, "REJECTED", reason));
        closeWithoutClear(operation);
        message(operation.staffId, Component.text(staffMessage, NamedTextColor.RED));
    }

    private void tick(Player target, FakeBaseOperation operation) {
        if (!current(operation)) {
            operation.cancelTask();
            return;
        }
        if (!staffMode.active(operation.staffId)) {
            closeOperation(operation, operation.staffId, "STAFF_MODE_EXITED");
            return;
        }
        if (!target.isOnline() || !target.getWorld().getUID().equals(operation.worldId)) {
            closeOperation(operation, operation.staffId, "WORLD_OR_SERVER_CHANGED");
            return;
        }
        if (FakeBasePresentation.distanceSquared(target.getLocation(), operation.anchor) > MAX_DISTANCE * MAX_DISTANCE) {
            closeOperation(operation, operation.staffId, "DISTANCE_LIMIT");
            return;
        }
        java.time.Instant now = clock.instant();
        if (operation.expired(now)) {
            closeOperation(operation, operation.staffId, "TIMEOUT");
            return;
        }
        outlineForStaff(operation);
        if (operation.markWarningIfDue(now, WARNING_LEAD)) {
            audits.recordBestEffort(audits.event(operation.operationId, operation.staffId, operation.targetId,
                    FakeBaseAuditAction.WARNING_SENT, "COMMITTED", "FOUR_MINUTE_WARNING"));
            message(operation.staffId, FakeBasePresentation.controls(
                    operation.template.label() + " expires in about 1 minute.", target.getName(), NamedTextColor.YELLOW, operation.template.ore() == null));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProbeOreMined(BlockBreakEvent event) {
        var block = event.getBlock();
        FakeBaseOperation probe = observationFor(event.getPlayer(), block.getWorld());
        if (probe != null && probe.template.ore() != null && probe.template.ore().acceptsHost(block.getType())
                && probe.occupies(block.getX(), block.getY(), block.getZ())) {
            reportReaction(probe, "mined a block shown as a decoy", "ORE_CELL_MINED");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProbeBaseInteraction(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND
                || (event.getAction() != Action.LEFT_CLICK_BLOCK && event.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        var block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        FakeBaseOperation probe = observationFor(event.getPlayer(), block.getWorld());
        if (probe != null && probe.template.ore() == null && probe.occupies(block.getX(), block.getY(), block.getZ())) {
            reportReaction(probe, "interacted at a decoy block", "BASE_CELL_INTERACTED");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProbeBaseEntry(PlayerMoveEvent event) {
        Location to = event.getTo();
        Location from = event.getFrom();
        if (event instanceof PlayerTeleportEvent || to == null || !Objects.equals(from.getWorld(), to.getWorld())) {
            return;
        }
        FakeBaseOperation probe = observationFor(event.getPlayer(), to.getWorld());
        if (probe != null && probe.template.ore() == null && probe.bounds.entered(from, to)) {
            reportReaction(probe, "entered the decoy footprint", "BASE_FOOTPRINT_ENTERED");
        }
    }

    private FakeBaseOperation observationFor(Player player, World world) {
        FakeBaseOperation probe = activeByTarget.get(player.getUniqueId());
        return probe != null && world != null && probe.worldId.equals(world.getUID()) ? probe : null;
    }

    private void reportReaction(FakeBaseOperation probe, String description, String auditReason) {
        if (!current(probe) || !probe.markReaction(clock.instant())) {
            return;
        }
        audits.recordBestEffort(audits.event(probe.operationId, probe.staffId, probe.targetId,
                FakeBaseAuditAction.REACTED, "OBSERVED", auditReason));
        Component alert = FakeProbeStaffFeedback.alert(probe, description);
        forFeedbackRecipient(probe, false, staff -> staff.sendMessage(alert));
    }

    private void outlineForStaff(FakeBaseOperation probe) {
        forFeedbackRecipient(probe, true, staff -> {
            if (current(probe) && staffMode.authorityActive(staff.getUniqueId())
                    && staff.getWorld().getUID().equals(probe.worldId)
                    && FakeBasePresentation.distanceSquared(staff.getLocation(), probe.anchor) <= MAX_DISTANCE * MAX_DISTANCE) {
                FakeProbeStaffFeedback.outline(staff, probe);
            }
        });
    }

    private void forFeedbackRecipient(FakeBaseOperation probe, boolean onDutyOnly, Consumer<Player> action) {
        plugin.getServer().getGlobalRegionScheduler().execute(plugin, () -> {
            if (closed.get()) {
                return;
            }
            for (Player online : plugin.getServer().getOnlinePlayers()) {
                UUID id = online.getUniqueId();
                if (!probe.targetId.equals(id) && (!onDutyOnly || staffMode.authorityActive(id))) {
                    onEntity(id, staff -> {
                        if (!closed.get() && FakeProbeStaffFeedback.isModerator(staff)) {
                            action.accept(staff);
                        }
                    });
                }
            }
        });
    }

    public void visitFromAlert(Player staff, String rawId) {
        UUID operationId;
        try {
            operationId = UUID.fromString(rawId);
        } catch (IllegalArgumentException invalid) {
            staff.sendMessage(StaffMessageStyle.warning("This probe link is invalid."));
            return;
        }
        FakeBaseOperation probe = activeByTarget.values().stream()
                .filter(active -> operationId.equals(active.operationId)).findFirst().orElse(null);
        visits.visit(staff, probe);
    }

    private boolean availableForVisit(FakeBaseOperation probe) {
        return current(probe) && probe.reacted() && !probe.expired(clock.instant());
    }

    private void recordAlertVisit(UUID staffId, FakeBaseOperation probe) {
        audits.recordBestEffort(audits.event(probe.operationId, staffId, probe.targetId,
                FakeBaseAuditAction.TELEPORTED, "COMMITTED", "STAFF_ALERT_VISIT"));
    }

    private void teleportViewer(Player staff, FakeBaseOperation operation) {
        if (!canStartViewerTeleport(staff, operation)) {
            return;
        }
        World world = plugin.getServer().getWorld(operation.worldId);
        if (world == null) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("The fake-base world is no longer available.", NamedTextColor.RED)));
            return;
        }
        Location destination = new Location(
                world, operation.anchor.x() + 0.5D, operation.anchor.y(), operation.anchor.z() + 0.5D);
        UUID staffId = staff.getUniqueId();
        staff.teleportAsync(destination).whenComplete((moved, failure) ->
                onEntity(staffId, currentStaff -> completeViewerTeleport(currentStaff, operation, moved, failure)));
    }

    private boolean canStartViewerTeleport(Player staff, FakeBaseOperation operation) {
        return current(operation) && canControl(staff, operation);
    }

    private void completeViewerTeleport(Player staff, FakeBaseOperation operation, Boolean moved, Throwable failure) {
        if (!successfulViewerTeleport(staff, operation, moved, failure)) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("Fake-base teleport failed safely.", NamedTextColor.RED)));
            return;
        }
        UUID viewerId = staff.getUniqueId();
        if (!operation.addViewerIfOpen(viewerId)) {
            return;
        }
        if (!renderer.show(staff, operation.worldId, operation.anchor, operation.template)) {
            operation.removeViewer(viewerId);
            renderer.clear(staff, operation.worldId, operation.anchor, operation.template);
            staff.sendMessage(StaffMessageStyle.style(Component.text("Fake-base viewer render failed safely.", NamedTextColor.RED)));
            return;
        }
        if (!operation.retainViewerAfterRender(viewerId)) {
            renderer.clear(staff, operation.worldId, operation.anchor, operation.template);
            return;
        }
        audits.recordBestEffort(audits.event(operation.operationId, staff.getUniqueId(), operation.targetId,
                FakeBaseAuditAction.TELEPORTED, "COMMITTED", "STAFF_TELEPORT"));
        staff.sendMessage(StaffMessageStyle.style(Component.text("Viewing " + operation.template.label() + ".", StaffMessageStyle.THEME_COPPER)));
    }

    private boolean successfulViewerTeleport(Player staff, FakeBaseOperation operation, Boolean moved, Throwable failure) {
        return failure == null && Boolean.TRUE.equals(moved) && current(operation)
                && canControl(staff, operation) && staff.getWorld().getUID().equals(operation.worldId);
    }

    private FakeBaseOperation controllable(Player staff, Player target) {
        if (!authorized(staff) || target == null) {
            return null;
        }
        FakeBaseOperation operation = activeByTarget.get(target.getUniqueId());
        if (operation == null || !operation.open()) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("That player has no active visual probe.", NamedTextColor.RED)));
            return null;
        }
        if (!canControl(staff, operation)) {
            staff.sendMessage(StaffMessageStyle.style(Component.text("You do not control that fake-base operation.", NamedTextColor.RED)));
            return null;
        }
        return operation;
    }

    private boolean canControl(Player staff, FakeBaseOperation operation) {
        return authorized(staff) && (operation.staffId.equals(staff.getUniqueId())
                || staff.hasPermission(MANAGE_ANY_PERMISSION));
    }

    private void closeOperation(FakeBaseOperation operation, UUID actorId, String reason) {
        if (!operation.close()) {
            return;
        }
        unregister(operation);
        for (UUID viewerId : operation.viewersSnapshot()) {
            onEntity(viewerId, viewer -> renderer.clear(viewer, operation.worldId, operation.anchor, operation.template));
        }
        audits.recordBestEffort(audits.event(operation.operationId, actorId, operation.targetId,
                FakeBaseAuditAction.CLEARED, "COMMITTED", reason));
        if (!closed.get()) {
            message(operation.staffId, Component.text(operation.template.label() + " cleared: " + reason, NamedTextColor.GRAY));
        }
    }

    private void closeWithoutClear(FakeBaseOperation operation) {
        if (operation.close()) {
            unregister(operation);
        }
    }

    private void unregister(FakeBaseOperation operation) {
        synchronized (registryLock) {
            activeByTarget.remove(operation.targetId, operation);
        }
    }

    private void auditThen(
            FakeBaseOperation operation, UUID actorId, FakeBaseAuditAction action,
            String outcome, String reason, Runnable success
    ) {
        FakeBaseAuditStore loaded = audits.loadedStore();
        if (loaded == null) {
            rejectUnavailableAudit(operation, actorId, action);
            return;
        }
        FakeBaseAuditEvent event = audits.event(operation.operationId, actorId, operation.targetId, action, outcome, reason);
        if (!audits.submit(() -> recordThen(loaded, event, operation, actorId, action, success))) {
            if (action == FakeBaseAuditAction.CREATED) {
                closeWithoutClear(operation);
            }
            message(actorId, Component.text("The bounded work queue is full; fake-base action rejected.", NamedTextColor.RED));
        }
    }

    private void rejectUnavailableAudit(FakeBaseOperation operation, UUID actorId, FakeBaseAuditAction action) {
        if (action == FakeBaseAuditAction.CREATED) {
            closeWithoutClear(operation);
        }
        message(actorId, Component.text("Fake-base audit storage is unavailable; action rejected.", NamedTextColor.RED));
    }

    private void recordThen(
            FakeBaseAuditStore store, FakeBaseAuditEvent event, FakeBaseOperation operation,
            UUID actorId, FakeBaseAuditAction action, Runnable success
    ) {
        try {
            store.record(event);
            success.run();
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.SEVERE, "Fake-base durable audit/action failed", exception);
            if (action == FakeBaseAuditAction.CREATED) {
                closeWithoutClear(operation);
            }
            message(actorId, Component.text("Fake-base audit/action failed; action was not applied.", NamedTextColor.RED));
        }
    }

    private void onEntity(UUID playerId, java.util.function.Consumer<Player> operation) {
        handoff.execute(playerId, operation, () -> { });
    }

    private void message(UUID playerId, Component message) {
        onEntity(playerId, player -> player.sendMessage(message));
    }

    private int activeForStaff(UUID staffId) {
        return (int) activeByTarget.values().stream()
                .filter(FakeBaseOperation::open)
                .filter(operation -> operation.staffId.equals(staffId))
                .count();
    }

    private boolean current(FakeBaseOperation operation) {
        return !closed.get() && operation.open() && activeByTarget.get(operation.targetId) == operation;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        FakeBaseOperation targetOperation = activeByTarget.get(playerId);
        if (targetOperation != null) {
            closeOperation(targetOperation, targetOperation.staffId, "TARGET_DISCONNECTED");
        }
        for (FakeBaseOperation operation : List.copyOf(activeByTarget.values())) {
            if (operation.staffId.equals(playerId)) {
                closeOperation(operation, operation.staffId, "CONTROLLING_STAFF_DISCONNECTED");
            } else {
                operation.removeViewer(playerId);
            }
        }
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        FakeBaseOperation targetOperation = activeByTarget.get(playerId);
        if (targetOperation != null) {
            closeOperation(targetOperation, targetOperation.staffId, "TARGET_WORLD_CHANGED");
        }
        for (FakeBaseOperation operation : activeByTarget.values()) {
            operation.removeViewer(playerId);
        }
    }

    @EventHandler
    public void onPluginDisable(PluginDisableEvent event) {
        if (event.getPlugin() == plugin) {
            close();
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        for (FakeBaseOperation operation : List.copyOf(activeByTarget.values())) {
            closeOperation(operation, operation.staffId, "PLUGIN_DISABLE_OR_RELOAD");
        }
        synchronized (registryLock) {
            activeByTarget.clear();
        }
    }
}
