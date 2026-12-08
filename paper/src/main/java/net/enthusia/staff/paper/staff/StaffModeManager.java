package net.enthusia.staff.paper.staff;

import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.enthusia.staff.paper.presentation.FrontierStaffPresentation;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.ports.StaffPreferenceStore;
import net.enthusia.staff.domain.ports.StaffSessionStore;
import net.enthusia.staff.domain.staff.StaffSessionOwnership;
import net.enthusia.staff.domain.staff.StaffSessionSnapshot;
import net.enthusia.staff.domain.staff.StaffSessionState;
import net.enthusia.staff.paper.auth.PaperStaffRankResolver;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class StaffModeManager implements Listener {
    private static final String INVENTORY_EDIT_ACTION = "inventory-edit";
    public static final String UNRESTRICTED_PERMISSION = "enthusiastaff.identity.unrestricted";
    private static final String STAFF_MODE_RANK_REQUIRED_MESSAGE =
            "Your rank no longer allows Staff Mode. Restoring your saved state.";
    private final Plugin plugin;
    private final Clock clock;
    private final Instant runtimeStartedAt;
    private final String serverId;
    private final Supplier<StaffSessionStore> store;
    private final Supplier<StaffPreferenceStore> preferences;
    private final ExecutorService workers;
    private final StaffStateCodec codec = new StaffStateCodec();
    private final CombatStatusAdapter combat;
    private final NamespacedKey staffToolKey;
    private final NamespacedKey staffToolOwnerKey;
    private final NamespacedKey staffToolSessionKey;
    private final Map<UUID, StaffSessionSnapshot> active = new ConcurrentHashMap<>();
    private final Map<UUID, StaffSessionSnapshot> pendingLocalSessions = new ConcurrentHashMap<>();
    private final Map<UUID, StaffRank> ranks = new ConcurrentHashMap<>();
    private final Map<UUID, String> toolSessions = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> closedToolCleanups = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> toolInventoryPreferences = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> toolPreferenceWrites = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> unrestrictedIdentities = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> transitions = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> handoffGaps = ConcurrentHashMap.newKeySet();
    private final StaffModeRecoveryGate recoveryGate = new StaffModeRecoveryGate(transitions);
    private final java.util.Set<UUID> profileApplications = ConcurrentHashMap.newKeySet();
    private final java.util.Set<UUID> snapshotRestorations = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ConcurrentMap<UUID, Object> pendingRankChecks =
            new ConcurrentHashMap<>();
    private final StaffRecoveryRetryRegistry scheduledRecoveryRetries = new StaffRecoveryRetryRegistry();
    private final java.util.Set<UUID> storageNotReadyNotices = ConcurrentHashMap.newKeySet();
    private final StaffModeHandoffIntentRegistry handoffResumes;
    private final StaffModeSourceHandoffRegistry sourceHandoffs = new StaffModeSourceHandoffRegistry();
    private final StaffModeActivationCoordinator activation;
    private final StaffToolLayout toolLayout;
    private final AtomicBoolean rankReconciliationStarted = new AtomicBoolean();
    private volatile Consumer<UUID> exitListener = ignored -> {
    };
    private volatile Consumer<UUID> presenceListener = ignored -> { };
    private volatile Consumer<StaffSessionSnapshot> activeSessionListener = ignored -> {
    };
    private volatile Consumer<UUID> gameModeTransitionGuardBegin = ignored -> {
    };
    private volatile Consumer<UUID> gameModeTransitionGuardEnd = ignored -> {
    };
    private volatile net.enthusia.staff.paper.audit.StaffActionLogger actionLogger;
    private volatile java.util.function.Function<UUID, Boolean> vanishedLookup = id -> false;
    private volatile Consumer<Player> entryListener = ignored -> { };

    public StaffModeManager(
            JavaPlugin plugin,
            Clock clock,
            String serverId,
            Supplier<StaffSessionStore> store,
            Supplier<StaffPreferenceStore> preferences,
            ExecutorService workers
    ) {
        this((Plugin) plugin, clock, serverId, store, preferences, workers);
    }

    StaffModeManager(
            Plugin plugin,
            Clock clock,
            String serverId,
            Supplier<StaffSessionStore> store,
            Supplier<StaffPreferenceStore> preferences,
            ExecutorService workers
    ) {
        this.plugin = plugin;
        this.toolLayout = StaffToolLayout.load(plugin.getConfig());
        this.clock = clock;
        this.runtimeStartedAt = clock.instant();
        this.serverId = serverId;
        this.store = store;
        this.preferences = java.util.Objects.requireNonNull(preferences, "preferences");
        this.workers = workers;
        this.handoffResumes = new StaffModeHandoffIntentRegistry(clock);
        this.combat = new CombatStatusAdapter(plugin);
        this.staffToolKey = new NamespacedKey(plugin, "staff_tool");
        this.staffToolOwnerKey = new NamespacedKey(plugin, "staff_tool_owner");
        this.staffToolSessionKey = new NamespacedKey(plugin, "staff_tool_session");
        this.activation = new StaffModeActivationCoordinator(
                clock,
                workers,
                plugin.getLogger(),
                active,
                ranks,
                transitions
        );
    }

    public boolean active(UUID playerId) {
        return active.containsKey(playerId) || handoffGaps.contains(playerId);
    }

    public UUID activeSessionId(UUID playerId) {
        StaffSessionSnapshot session = active.get(playerId);
        return session == null ? null : session.sessionId();
    }

    public boolean transitioning(UUID playerId) {
        return playerId != null && transitions.contains(playerId);
    }

    public boolean authorityActive(UUID playerId) {
        return playerId != null
                && active.containsKey(playerId)
                && !transitions.contains(playerId);
    }

    /**
     * Player-originated Staff actions may treat explicitly unrestricted identities as permanently
     * on duty. The identity cache is refreshed from the live LuckPerms permission context while
     * the player is online; it does not grant anything to an unknown/offline UUID.
     */
    public boolean authorityActiveOrUnrestricted(UUID playerId) {
        return authorityActive(playerId) || unrestricted(playerId);
    }

    public boolean unrestricted(UUID playerId) {
        return playerId != null && unrestrictedIdentities.contains(playerId);
    }

    /**
     * Returns whether the currently applied Staff Mode profile is the Helper observer profile.
     *
     * <p>This deliberately reads the session's cached rank instead of live permissions so Helper
     * protections remain fail-closed while a rank removal/change is being reconciled. The backing
     * maps are concurrent, so callers may safely use this from another entity scheduler.</p>
     */
    boolean helperObserverActive(UUID playerId) {
        return playerId != null
                && active.containsKey(playerId)
                && ranks.get(playerId) == StaffRank.HELPER;
    }

    /**
     * Returns the authoritative Staff Mode session rank, or null if the player
     * has no active session or the rank is currently being reconciled.
     * Callers must treat null as fail-closed while Staff Mode is active.
     */
    public StaffRank sessionRank(UUID playerId) {
        return playerId == null ? null : ranks.get(playerId);
    }

    public void setPresenceListener(Consumer<UUID> listener) {
        presenceListener = java.util.Objects.requireNonNull(listener);
    }

    public CombatStatusAdapter combat() {
        return combat;
    }

    public boolean restoringSavedState(UUID playerId) {
        return snapshotRestorations.contains(playerId);
    }

    public void setExitListener(Consumer<UUID> exitListener) {
        this.exitListener = java.util.Objects.requireNonNull(exitListener);
    }

    public void setActiveSessionListener(Consumer<StaffSessionSnapshot> listener) {
        activeSessionListener = java.util.Objects.requireNonNull(listener);
    }

    /**
     * Registers the vanish game-mode guard so staff-mode profile transitions are recognized as
     * plugin-initiated instead of being cancelled (C1: entering staff mode while vanished as
     * ADMIN/FOUNDER previously deadlocked on the vanish listener's gamemode cancellation).
     */
    public void setGameModeTransitionGuard(Consumer<UUID> begin, Consumer<UUID> end) {
        this.gameModeTransitionGuardBegin = java.util.Objects.requireNonNull(begin, "begin");
        this.gameModeTransitionGuardEnd = java.util.Objects.requireNonNull(end, "end");
    }

    /** Installs the staff-action audit logger (overnight permission model: tiered allow+log). */
    public void setActionLogger(net.enthusia.staff.paper.audit.StaffActionLogger actionLogger) {
        this.actionLogger = actionLogger;
    }

    /** Lets the manager read vanish state for audit lines without depending on VanishManager. */
    public void setVanishedLookup(java.util.function.Function<UUID, Boolean> vanishedLookup) {
        this.vanishedLookup = java.util.Objects.requireNonNull(vanishedLookup, "vanishedLookup");
    }

    /** Fresh entry only: handoffs and recovery preserve their existing visibility choice. */
    public void setEntryListener(Consumer<Player> entryListener) {
        this.entryListener = java.util.Objects.requireNonNull(entryListener, "entryListener");
    }

    /**
     * Resolves the caller's on-duty tier, or {@code null} while a transition is in progress or
     * the rank cannot be resolved (fail-closed callers must block).
     */
    public StaffDutyTier dutyTier(Player player) {
        return StaffDutyTier.of(rankForAction(player));
    }

    private void audit(Player player, StaffRank rank, String action, String detail) {
        net.enthusia.staff.paper.audit.StaffActionLogger logger = actionLogger;
        if (logger == null) {
            return;
        }
        UUID playerId = player.getUniqueId();
        String playerName = player.getName();
        boolean vanished;
        try {
            vanished = vanishedLookup.apply(playerId);
        } catch (RuntimeException exception) {
            vanished = false;
        }
        boolean onDuty = authorityActive(playerId);
        logger.log(playerId, playerName, rank, vanished, onDuty, action, detail);
    }

    /**
     * Logs a successfully committed vanish state transition without requiring
     * an online player callback. Runs from VanishManager's persistence worker;
     * actor identity was captured on the player owner thread before dispatch.
     */
    public void logCommittedVisibilityTransition(
            UUID playerId, String playerName, StaffRank rank, boolean vanished
    ) {
        net.enthusia.staff.paper.audit.StaffActionLogger logger = actionLogger;
        if (logger == null) {
            return;
        }
        try {
            logger.recordStaffAction(playerId, playerName, rank, vanished,
                    authorityActive(playerId),
                    vanished ? "vanish-enabled" : "vanish-disabled",
                    "durable-visibility-transition");
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Committed vanish transition audit failed", exception);
        }
    }

    /**
     * Writes one staff-action audit line for an allowed on-duty world/inventory interaction
     * (Mod logged-not-blocked, Developer/Admin/Founder unrestricted-but-logged). Never throws.
     */
    public void logStaffAction(Player player, String action, String detail) {
        try {
            audit(player, rankForAction(player), action, detail);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.FINE, "Staff action audit failed for " + action, exception);
        }
    }

    // Shared with the protected-container audit to retain material/count without NBT.
    static String describe(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return "empty";
        }
        return item.getType() + "x" + item.getAmount();
    }

    public boolean prepareBackendHandoffResume(UUID playerId, UUID transferId) {
        if (!handoffResumes.prepare(playerId, transferId)) {
            return false;
        }
        handoffGaps.add(playerId);
        return true;
    }

    public boolean cancelBackendHandoffResume(UUID playerId, UUID transferId) {
        handoffResumes.cancel(playerId, transferId);
        abandonHandoffGap(playerId);
        return true;
    }

    public CompletableFuture<Boolean> rollbackBackendHandoff(UUID playerId, UUID transferId) {
        handoffResumes.cancel(playerId, transferId);
        handoffGaps.add(playerId);
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        onEntity(playerId, player -> {
            StaffRank rank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
            if (rank == null || !rank.canUseStaffMode()) {
                abandonHandoffGap(playerId);
                result.complete(false);
                return;
            }
            enter(player, rank);
            result.complete(active.containsKey(playerId) || transitions.contains(playerId));
        }, () -> {
            abandonHandoffGap(playerId);
            result.complete(false);
        });
        return result;
    }

    public CompletableFuture<Boolean> closeForBackendHandoff(
            UUID playerId,
            UUID expectedSessionId,
            long expectedRevision,
            UUID transferId
    ) {
        StaffSessionSnapshot runtime = active.get(playerId);
        if (transferId == null || !sourceHandoffs.begin(playerId, transferId)) {
            return CompletableFuture.completedFuture(false);
        }
        if (!validHandoffSource(runtime, expectedSessionId, expectedRevision)
                || !transitions.add(playerId)) {
            sourceHandoffs.finish(playerId, transferId);
            return CompletableFuture.completedFuture(false);
        }
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        if (!submit(() -> beginBackendHandoffClose(
                playerId, expectedSessionId, expectedRevision, transferId, result))) {
            sourceHandoffs.finish(playerId, transferId);
            transitions.remove(playerId);
            result.complete(false);
        }
        return result;
    }

    public boolean abortBackendHandoffSource(UUID playerId, UUID transferId) {
        return sourceHandoffs.abort(playerId, transferId);
    }

    public void startRankReconciliation() {
        if (!rankReconciliationStarted.compareAndSet(false, true)) {
            return;
        }
        plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            for (UUID playerId : active.keySet()) {
                Object ticket = beginRankCheck(playerId);
                if (ticket == null) {
                    continue;
                }
                try {
                    StaffRankReconciliationOwnerDispatcher.forward(
                            playerId, ticket, pendingRankChecks, this::onEntity, this::reconcileActiveRank
                    );
                } catch (RuntimeException failure) {
                    // One retiring player's scheduler must not terminate the periodic
                    // rank/permission revocation sweep for all other online staff.
                    plugin.getLogger().log(Level.WARNING,
                            "Staff rank owner check could not be scheduled for " + playerId, failure);
                }
            }
        }, 20L, 20L);
    }

    /**
     * Reserve one unique reconciliation ticket only when there is no in-flight
     * check for this UUID. The compare-and-insert still handles concurrent
     * quit/rejoin/retirement; the fast precheck avoids repeated allocations.
     */
    private Object beginRankCheck(UUID playerId) {
        if (pendingRankChecks.containsKey(playerId)) {
            return null;
        }
        Object ticket = new Object();
        return pendingRankChecks.putIfAbsent(playerId, ticket) == null ? ticket : null;
    }
    public void enter(Player player, StaffRank rank) {
        java.util.Objects.requireNonNull(rank, "rank");
        if (!rank.canUseStaffMode()) {
            player.sendMessage(StaffMessageStyle.error("Your rank cannot use Staff Mode."));
            return;
        }
        UUID playerId = player.getUniqueId();
        if (retryHeldRecovery(player)) {
            return;
        }
        if (!transitions.add(playerId)) {
            player.sendMessage(StaffMessageStyle.style(Component.text("A staff-mode transition is already in progress.")));
            return;
        }
        CombatStatusAdapter.Status combatStatus = combat.status(player);
        if (combatStatus != CombatStatusAdapter.Status.CLEAR) {
            failEntry(playerId);
            player.sendMessage(StaffMessageStyle.style(Component.text(combatStatus == CombatStatusAdapter.Status.TAGGED
                    ? "You cannot enter staff mode while combat tagged."
                    : "Combat state could not be verified; staff mode entry failed safely.")));
            return;
        }
        StaffStateCodec.Captured captured;
        try {
            // Never let a leaked staff flag be captured as the player's normal
            // state; the exit restore would then reapply it forever.
            repairLegacyInvulnerability(player);
            captured = codec.capture(player, serverId);
        } catch (RuntimeException exception) {
            failEntry(playerId);
            plugin.getLogger().log(Level.SEVERE, "Staff state snapshot capture failed", exception);
            player.sendMessage(StaffMessageStyle.style(Component.text("Your state could not be snapshotted; staff mode was not entered.")));
            return;
        }
        if (!submit(() -> {
            StaffSessionStore loaded = store.get();
            if (loaded == null) {
                failEntry(playerId);
                message(playerId, "Staff session storage is not ready; your inventory was not changed.");
                return;
            }
            try {
                StaffSessionSnapshot session = loaded.begin(
                        playerId, serverId, captured.schemaVersion(), captured.checksum(),
                        captured.snapshot(), clock.instant()
                );
                if (!serverId.equals(session.serverId()) || session.state() != StaffSessionState.ACTIVE) {
                    throw new IllegalStateException(
                            "staff session entry returned a snapshot not actively owned by this backend"
                    );
                }
                rememberToolInventoryPreference(playerId);
                pendingLocalSessions.put(playerId, session);
                onEntity(
                        playerId,
                        current -> activateFreshSession(
                                playerId,
                                session,
                                loaded,
                                current,
                                rank
                        ),
                        () -> detachUnappliedLease(playerId, session, loaded, captured.checksum())
                );
            } catch (RuntimeException exception) {
                failEntry(playerId);
                plugin.getLogger().log(Level.SEVERE, "Staff session entry failed", exception);
                message(playerId, "Staff mode entry failed before your inventory was changed.");
            }
        })) {
            failEntry(playerId);
            player.sendMessage(StaffMessageStyle.style(Component.text("The bounded work queue is full; staff mode was not entered.")));
        }
    }

    private void activateFreshSession(UUID playerId, StaffSessionSnapshot session, StaffSessionStore loaded,
            Player player, StaffRank rank) {
        activateDurableSession(playerId, session, loaded, player, rank,
                StaffModeActivationCoordinator.ActivationPath.INITIAL_ENTRY,
                "");
        if (active.get(playerId) == session) {
            logStaffAction(player, "staff-mode-entered",
                    StaffModeLifecycleAudit.detail(session.sessionId(), "fresh-entry", "initial"));
            entryListener.accept(player);
            sendInventoryEntryMessage(player);
        }
    }

    public void exit(Player player) {
        UUID playerId = player.getUniqueId();
        if (retryHeldRecovery(player)) {
            return;
        }
        StaffSessionSnapshot localSession = active.get(playerId);
        if (localSession == null
                || localSession.state() != StaffSessionState.ACTIVE
                || !serverId.equalsIgnoreCase(localSession.serverId())) {
            player.sendMessage(StaffMessageStyle.style(Component.text(
                    "Staff Mode is still resuming on this backend; try the command again shortly."
            )));
            return;
        }
        if (!transitions.add(playerId)) {
            player.sendMessage(StaffMessageStyle.style(Component.text("A staff-mode transition is already in progress.")));
            return;
        }
        beginDurableExit(playerId, "Staff mode exit");
    }

    private boolean retryHeldRecovery(Player player) {
        if (!recoveryGate.retryable(player.getUniqueId())) {
            return false;
        }
        recover(player);
        player.sendMessage(StaffMessageStyle.style(Component.text(
                "Retrying your saved Staff Mode session; wait for recovery before toggling again."
        )));
        return true;
    }

    // Handoff resume must snapshot the destination backend's native player state before
    // transferred vanish state is applied later in the same join event.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        isUnrestricted(player);
        if (handoffResumes.consume(playerId).isPresent()) {
            StaffRank rank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
            if (rank == null || !rank.canUseStaffMode()) {
                abandonHandoffGap(playerId);
                player.sendMessage(StaffMessageStyle.style(Component.text(
                        "Staff Mode could not resume because your explicit staff rank is unavailable."
                )));
            }
            // Rank loss cannot authorize a fresh entry, but it must not skip durable
            // recovery of an existing detached or closing session.
            // PREPARE is only a fast-path hint. The source detach may still be committing,
            // so use durable recovery/rebind instead of a one-shot new Staff entry.
            // Rank loss still needs durable recovery to retire an eligible detached lease.
            recover(playerId, rank);
            return;
        }
        if (handoffGaps.contains(playerId)) {
            abandonHandoffGap(playerId);
        }
        recover(player);
    }

    public void recover(Player player) {
        recover(
                player.getUniqueId(),
                PaperStaffRankResolver.resolve(player::hasPermission).orElse(null)
        );
    }

    public void recover(UUID playerId, StaffRank rankSnapshot) {
        recover(playerId, rankSnapshot, recoveryGate.beginAttempt(playerId));
    }

    private void recover(UUID playerId, StaffRank rankSnapshot, Object recoveryAttempt) {
        if (recoveryAttempt == null) {
            return;
        }
        if (!submit(() -> {
            StaffSessionStore loaded = store.get();
            if (loaded == null) {
                recoveryGate.retry(playerId, recoveryAttempt);
                // Actually schedule the retry the old message only promised: a
                // backend whose storage is briefly not ready at join (startup
                // race, or a degraded destination during a transfer) otherwise
                // stranded the player until they happened to re-run /staff.
                // The notice fires once per continuous outage so a permanently
                // degraded backend does not spam the player on every retry.
                if (storageNotReadyNotices.add(playerId)) {
                    message(
                            playerId,
                            "Staff session storage is not ready; recovery will keep retrying while you stay online."
                    );
                }
                scheduleRecoveryRetry(playerId);
                return;
            }
            storageNotReadyNotices.remove(playerId);
            try {
                StaffSessionSnapshot session = loaded.active(playerId).orElse(null);
                if (session == null) {
                    finishInactiveRecovery(playerId, rankSnapshot, recoveryAttempt);
                    return;
                }
                if (StaffSessionOwnership.detached(session.serverId())) {
                    recoverDetachedSession(playerId, session, loaded, recoveryAttempt);
                    return;
                }
                if (!session.serverId().equalsIgnoreCase(serverId)) {
                    // A backend switch can race the source's quit/detach write. Do not turn
                    // that normal race into RECOVERY_REQUIRED or block the destination.
                    if (recoveryGate.retry(playerId, recoveryAttempt)) {
                        scheduleRecoveryRetry(playerId);
                    }
                    return;
                }
                pendingLocalSessions.put(playerId, session);
                if (staleFromPriorRuntime(session)) {
                    recoverPriorRuntimeSession(playerId, session, loaded);
                    return;
                }
                if (session.state() == StaffSessionState.EXITING
                        || session.state() == StaffSessionState.RECOVERY_REQUIRED) {
                    StaffSessionSnapshot restoring = session.state() == StaffSessionState.RECOVERY_REQUIRED
                            ? loaded.beginExit(playerId, clock.instant()).orElseThrow(() ->
                                    new IllegalStateException("recovery-required staff session disappeared during exit"))
                            : session;
                    restoreAndVerify(playerId, restoring, loaded);
                    return;
                }
                if (StaffModeRankReconciliationPolicy.decide(null, rankSnapshot)
                        == StaffModeRankReconciliationPolicy.Action.EXIT_SESSION) {
                    StaffSessionSnapshot exiting = loaded.beginExit(playerId, clock.instant()).orElseThrow(() ->
                            new IllegalStateException("active staff session disappeared during rank-removal exit"));
                    message(playerId, STAFF_MODE_RANK_REQUIRED_MESSAGE);
                    restoreAndVerify(playerId, exiting, loaded, "rank-removed");
                    return;
                }
                rememberToolInventoryPreference(playerId);
                onRecoveryEntity(playerId, recoveryAttempt, current -> finishActiveRecovery(playerId, session, loaded, current));
            } catch (RuntimeException exception) {
                recoveryGate.retry(playerId, recoveryAttempt);
                plugin.getLogger().log(Level.SEVERE, "Staff session recovery failed", exception);
                message(playerId, "Your staff session could not be recovered automatically; contact an administrator.");
            }
        })) {
            recoveryGate.retry(playerId, recoveryAttempt);
            message(playerId, "The bounded work queue is full; staff session recovery did not start.");
        }
    }

    private void finishInactiveRecovery(UUID playerId, StaffRank rankSnapshot, Object recoveryAttempt) {
        onEntity(playerId,
                player -> finishInactiveRecoveryOnEntity(playerId, rankSnapshot, recoveryAttempt, player),
                () -> finishRetiredInactiveRecovery(playerId, recoveryAttempt),
                exception -> {
                    recoveryGate.retry(playerId, recoveryAttempt);
                    plugin.getLogger().log(Level.SEVERE, "Inactive Staff tool cleanup could not be scheduled", exception);
                });
    }

    private void finishInactiveRecoveryOnEntity(UUID playerId, StaffRank rankSnapshot, Object recoveryAttempt,
                                                Player player) {
        try {
            // Ownership, player mutation and fence release are atomic with respect
            // to clear/retry/new recovery; the callback never runs database work.
            AtomicBoolean completedExit = new AtomicBoolean();
            boolean completed = recoveryGate.complete(playerId, recoveryAttempt,
                    () -> cleanInactiveState(playerId, player, completedExit));
            if (completed && completedExit.get()) {
                notifyRuntimeExit(playerId);
            }
            if (completed && handoffGaps.contains(playerId) && rankSnapshot != null && rankSnapshot.canUseStaffMode()) {
                enter(player, rankSnapshot);
            }
        } catch (RuntimeException exception) {
            recoveryGate.retry(playerId, recoveryAttempt);
            plugin.getLogger().log(Level.SEVERE, "Inactive Staff tool cleanup failed", exception);
        }
    }

    // Invoked inside recoveryGate.complete so eligibility and mutation share its monitor.
    private boolean cleanInactiveState(UUID playerId, Player player, AtomicBoolean completedExit) {
        UUID closedSession = closedToolCleanups.get(playerId);
        boolean localState = active.containsKey(playerId) || pendingLocalSessions.containsKey(playerId)
                || toolSessions.containsKey(playerId);
        if (localState && (closedSession == null || !ownsClosingSession(playerId, closedSession))) {
            return false;
        }
        removeStaffTools(player);
        repairLegacyInvulnerability(player);
        if (closedSession != null) {
            removeCompletedRuntimeState(playerId);
            completedExit.set(true);
        }
        return true;
    }

    private void finishRetiredInactiveRecovery(UUID playerId, Object recoveryAttempt) {
        AtomicBoolean abandonedGap = new AtomicBoolean();
        boolean completed = recoveryGate.complete(playerId, recoveryAttempt, () -> {
            abandonedGap.set(handoffGaps.remove(playerId));
            return true;
        });
        if (completed && abandonedGap.get()) {
            notifyRuntimeExit(playerId);
        }
    }

    private void recoverDetachedSession(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            Object attempt
    ) {
        switch (DetachedStaffSessionRecoveryPolicy.decide(session.state())) {
            case REBIND -> onRecoveryEntity(
                    playerId, attempt,
                    current -> resumeDetachedSession(playerId, session, loaded, current, attempt)
            );
            case RETIRE_RESTORED_LEASE -> retireRestoredDetachedSession(
                    playerId,
                    session,
                    loaded, attempt
            );
            case HOLD_INVALID_TRANSITION -> {
                recoveryGate.retry(playerId, attempt);
                plugin.getLogger().warning(
                        "Detached Staff Mode session has invalid transitional state"
                                + " staff=" + playerId
                                + " session=" + session.sessionId()
                                + " state=" + session.state()
                                + " server=" + session.serverId()
                );
                safeMessage(
                        playerId,
                        "Your Staff Mode recovery is paused because its detached session state is invalid;"
                                + " contact an administrator."
                );
            }
            case CLEAR_CLOSED -> recoveryGate.complete(playerId, attempt, () -> true);
            default -> throw new IllegalStateException(
                    "Unsupported detached Staff session recovery action for " + session.state()
            );
        }
    }

    private void retireRestoredDetachedSession(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            Object attempt
    ) {
        if (!recoveryGate.owns(playerId, attempt)) {
            return;
        }
        try {
            // DETACHED is published only after the source restored and verified its native state.
            // The store must compare the exact lease under its row lock; never restore it here.
            if (!loaded.retireDetached(session, clock.instant())) {
                recoveryGate.retry(playerId, attempt);
                safeMessage(playerId, "Your detached Staff Mode session changed; recovery remains pending.");
                return;
            }
            if (!recoveryGate.withAttempt(playerId, attempt,
                    () -> closedToolCleanups.put(playerId, session.sessionId()))) {
                return;
            }
            onEntity(playerId, player -> finishDetachedRetirement(playerId, player, attempt),
                    () -> recoveryGate.retry(playerId, attempt), exception -> {
                        recoveryGate.retry(playerId, attempt);
                        plugin.getLogger().log(Level.SEVERE, "Detached Staff cleanup could not be scheduled", exception);
                    });
        } catch (RuntimeException exception) {
            recoveryGate.retry(playerId, attempt);
            plugin.getLogger().log(Level.SEVERE, "Detached Staff Mode terminal recovery failed", exception);
            safeMessage(playerId, "Your detached Staff Mode session could not be recovered automatically.");
        }
    }

    private void finishDetachedRetirement(UUID playerId, Player player, Object attempt) {
        try {
            boolean completed = recoveryGate.complete(playerId, attempt, () -> {
                if (active.containsKey(playerId) || pendingLocalSessions.containsKey(playerId)) {
                    return false;
                }
                repairLegacyInvulnerability(player);
                removeStaffTools(player);
                removeCompletedRuntimeState(playerId);
                return true;
            });
            if (completed) {
                notifyRuntimeExit(playerId);
                safeMessage(playerId, "Staff Mode ended; your current backend inventory was preserved.");
            } else {
                recoveryGate.retry(playerId, attempt);
            }
        } catch (RuntimeException exception) {
            recoveryGate.retry(playerId, attempt);
            plugin.getLogger().log(Level.SEVERE, "Detached Staff cleanup failed", exception);
        }
    }

    private void resumeDetachedSession(
            UUID playerId,
            StaffSessionSnapshot expectedDetached,
            StaffSessionStore loaded,
            Player player,
            Object attempt
    ) {
        StaffRank rank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        if (rank == null || !rank.canUseStaffMode()) {
            if (!submit(() -> retireRestoredDetachedSession(playerId, expectedDetached, loaded, attempt))) {
                recoveryGate.retry(playerId, attempt);
            }
            return;
        }
        StaffStateCodec.Captured captured = captureDetachedState(playerId, player);
        if (captured == null) {
            return;
        }
        if (!submit(() -> rebindDetachedSession(playerId, loaded, rank, captured))) {
            recoveryGate.retry(playerId);
        }
    }

    private StaffStateCodec.Captured captureDetachedState(UUID playerId, Player player) {
        try {
            repairLegacyInvulnerability(player);
            return codec.capture(player, serverId);
        } catch (RuntimeException exception) {
            recoveryGate.retry(playerId);
            plugin.getLogger().log(Level.SEVERE, "Detached Staff Mode state capture failed", exception);
            return null;
        }
    }

    private void rebindDetachedSession(
            UUID playerId,
            StaffSessionStore loaded,
            StaffRank rank,
            StaffStateCodec.Captured captured
    ) {
        try {
            StaffSessionSnapshot rebound = loaded.begin(
                    playerId,
                    serverId,
                    captured.schemaVersion(),
                    captured.checksum(),
                    captured.snapshot(),
                    clock.instant()
            );
            validateDetachedRebind(rebound);
            rememberToolInventoryPreference(playerId);
            pendingLocalSessions.put(playerId, rebound);
            onEntity(
                    playerId,
                    current -> {
                        activateDurableSession(
                                playerId,
                                rebound,
                                loaded,
                                current,
                                rank,
                                StaffModeActivationCoordinator.ActivationPath.INITIAL_ENTRY,
                                "Your network Staff Mode session resumed on this backend."
                        );
                        if (active.get(playerId) == rebound) {
                            logStaffAction(current, "staff-mode-resumed",
                                    StaffModeLifecycleAudit.detail(rebound.sessionId(), "detached-rebind", "resume"));
                        }
                    },
                    () -> detachUnappliedLease(playerId, rebound, loaded, captured.checksum())
            );
        } catch (RuntimeException exception) {
            recoveryGate.retry(playerId);
            plugin.getLogger().log(Level.SEVERE, "Detached Staff Mode rebind failed", exception);
            scheduleRecoveryRetry(playerId);
        }
    }

    private void validateDetachedRebind(StaffSessionSnapshot rebound) {
        if (!serverId.equalsIgnoreCase(rebound.serverId())
                || rebound.state() != StaffSessionState.ACTIVE) {
            throw new IllegalStateException("detached Staff Mode session did not rebind to this backend");
        }
    }

    private void scheduleRecoveryRetry(UUID playerId) {
        scheduledRecoveryRetries.begin(playerId).ifPresent(ticket ->
                plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, ignored -> {
                    if (scheduledRecoveryRetries.consume(playerId, ticket)) {
                        onEntity(playerId, player -> recover(playerId,
                                PaperStaffRankResolver.resolve(player::hasPermission).orElse(null),
                                recoveryGate.beginRetryAttempt(playerId)));
                    }
                }, 20L));
    }

    private boolean staleFromPriorRuntime(StaffSessionSnapshot session) {
        return session.state() == StaffSessionState.ACTIVE && session.startedAt().isBefore(runtimeStartedAt);
    }

    private void recoverPriorRuntimeSession(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded
    ) {
        // A backend restart is not an intentional Staff Mode exit. Recover the backend-local
        // native state, detach the stale lease, then immediately capture this runtime's native
        // state and reapply the still-active network Staff Mode session.
        Object attempt = recoveryGate.attempt(playerId);
        onRecoveryEntity(playerId, attempt, player -> {
            try {
                if (!restoreSavedState(player, session)) {
                    recoveryGate.retry(playerId, attempt);
                    return;
                }
                String checksum = codec.verifiedRestorationChecksum(
                        player, session.serverId(), session.snapshot(), session.checksum());
                if (!submit(() -> {
                    try {
                        java.util.Optional<StaffSessionSnapshot> detached = loaded.detach(
                                playerId,
                                session.sessionId(),
                                session.revision(),
                                session.serverId(),
                                checksum,
                                clock.instant()
                        );
                        if (detached.isEmpty()) {
                            recoveryGate.retry(playerId, attempt);
                            scheduleRecoveryRetry(playerId);
                            return;
                        }
                        onRecoveryEntity(playerId, attempt, current -> resumeDetachedSession(
                                playerId, detached.orElseThrow(), loaded, current, attempt));
                    } catch (RuntimeException exception) {
                        recoveryGate.retry(playerId, attempt);
                        plugin.getLogger().log(Level.SEVERE, "Staff Mode restart rebind failed", exception);
                        scheduleRecoveryRetry(playerId);
                    }
                })) {
                    recoveryGate.retry(playerId, attempt);
                }
            } catch (RuntimeException exception) {
                recoveryGate.retry(playerId, attempt);
                plugin.getLogger().log(Level.SEVERE, "Staff Mode restart restoration failed", exception);
            }
        });
    }

    private void finishActiveRecovery(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            Player player
    ) {
        StaffRank currentRank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        if (StaffModeRankReconciliationPolicy.decide(null, currentRank)
                == StaffModeRankReconciliationPolicy.Action.EXIT_SESSION) {
            player.sendMessage(StaffMessageStyle.style(Component.text(
                    STAFF_MODE_RANK_REQUIRED_MESSAGE
            )));
            if (!submit(() -> {
                try {
                    StaffSessionSnapshot exiting = loaded.beginExit(playerId, clock.instant()).orElseThrow(() ->
                            new IllegalStateException("active staff session disappeared during recovery exit"));
                    restoreAndVerify(playerId, exiting, loaded, "rank-removed");
                } catch (RuntimeException exception) {
                    recoveryGate.retry(playerId);
                    plugin.getLogger().log(Level.SEVERE, "Staff session recovery exit failed", exception);
                    message(playerId, "Your staff session could not be recovered automatically; contact an administrator.");
                }
            })) {
                recoveryGate.retry(playerId);
                player.sendMessage(StaffMessageStyle.style(Component.text(
                        "The bounded work queue is full; staff session recovery did not continue."
                )));
            }
            return;
        }
        activateDurableSession(
                playerId,
                session,
                loaded,
                player,
                currentRank,
                StaffModeActivationCoordinator.ActivationPath.ACTIVE_RECOVERY,
                "Your active staff session was resumed."
        );
        if (active.get(playerId) == session) {
            logStaffAction(player, "staff-mode-resumed",
                    StaffModeLifecycleAudit.detail(session.sessionId(), "active-recovery", "resume"));
        }
    }

    private void activateDurableSession(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            Player player,
            StaffRank rank,
            StaffModeActivationCoordinator.ActivationPath path,
            String successMessage
    ) {
        boolean activated = activation.activate(
                playerId,
                session,
                loaded,
                rank,
                path,
                () -> {
                    StaffRank liveRank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
                    if (liveRank != rank || !rank.canUseStaffMode()) {
                        throw new IllegalStateException("Staff rank changed before Staff Mode activation");
                    }
                    applyStaffState(player, rank, path == StaffModeActivationCoordinator.ActivationPath.ACTIVE_RECOVERY);
                },
                () -> {
                    StaffSessionSnapshot exiting = loaded.beginExit(playerId, clock.instant()).orElseThrow(() ->
                            new IllegalStateException("staff session disappeared during activation rollback"));
                    restoreAndVerify(playerId, exiting, loaded);
                },
                message -> player.sendMessage(StaffMessageStyle.style(Component.text(message))),
                successMessage
        );
        if (!activated) {
            toolSessions.remove(playerId);
            return;
        }
        pendingLocalSessions.remove(playerId, session);
        handoffGaps.remove(playerId);
        try {
            presenceListener.accept(playerId);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Staff presence callback failed", exception);
        }
        try {
            activeSessionListener.accept(session);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Staff active-session callback failed", exception);
        }
    }

    private boolean validHandoffSource(
            StaffSessionSnapshot session,
            UUID expectedSessionId,
            long expectedRevision
    ) {
        return session != null
                && expectedSessionId != null
                && expectedRevision >= 0
                && session.sessionId().equals(expectedSessionId)
                && session.state() == StaffSessionState.ACTIVE
                && session.serverId().equalsIgnoreCase(serverId);
    }

    private void beginBackendHandoffClose(
            UUID playerId,
            UUID expectedSessionId,
            long expectedRevision,
            UUID transferId,
            CompletableFuture<Boolean> result
    ) {
        if (result.isCancelled()) {
            sourceHandoffs.abort(playerId, transferId);
            transitions.remove(playerId);
            return;
        }
        StaffSessionStore loaded = store.get();
        try {
            StaffSessionSnapshot current = loaded == null ? null : loaded.active(playerId).orElse(null);
            if (!validHandoffSource(current, expectedSessionId, expectedRevision)) {
                sourceHandoffs.finish(playerId, transferId);
                transitions.remove(playerId);
                result.complete(false);
                return;
            }
            restoreBackendHandoff(playerId, transferId, current, loaded, result);
        } catch (RuntimeException exception) {
            sourceHandoffs.finish(playerId, transferId);
            transitions.remove(playerId);
            plugin.getLogger().log(Level.SEVERE, "Staff backend handoff could not begin", exception);
            result.complete(false);
        }
    }

    private void restoreBackendHandoff(
            UUID playerId,
            UUID transferId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            CompletableFuture<Boolean> result
    ) {
        onEntity(playerId, player -> {
            try {
                if (!restoreSavedState(player, session)) {
                    markBackendHandoffRecovery(playerId, session, loaded, result, "Original location could not be restored");
                    return;
                }
                String checksum = codec.verifiedRestorationChecksum(
                        player, session.serverId(), session.snapshot(), session.checksum());
                if (result.isCancelled()) {
                    sourceHandoffs.abort(playerId, transferId);
                    markBackendHandoffRecovery(
                            playerId, session, loaded, result, "Staff handoff confirmation timed out");
                    return;
                }
                if (!submit(() -> completeBackendHandoff(
                        playerId, transferId, session, loaded, checksum, result))) {
                    sourceHandoffs.abort(playerId, transferId);
                    recoveryGate.retry(playerId);
                    removeRuntimeState(playerId);
                    result.complete(false);
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "Staff backend handoff restoration failed", exception);
                markBackendHandoffRecovery(playerId, session, loaded, result, "Runtime restoration failure");
            }
        }, () -> {
            recoveryGate.retry(playerId);
            result.complete(false);
        });
    }

    private void markBackendHandoffRecovery(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            CompletableFuture<Boolean> result,
            String reason
    ) {
        recoveryGate.retry(playerId);
        if (!submit(() -> {
            try {
                loaded.recoveryRequired(session.sessionId(), reason, clock.instant());
            } finally {
                result.complete(false);
            }
        })) {
            result.complete(false);
        }
    }

    private void completeBackendHandoff(
            UUID playerId,
            UUID transferId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            String restoredChecksum,
            CompletableFuture<Boolean> result
    ) {
        if (result.isCancelled()) {
            sourceHandoffs.abort(playerId, transferId);
            retainCancelledHandoffRecovery(playerId, session, loaded);
            return;
        }
        try {
            var committed = sourceHandoffs.commitIfActive(
                    playerId,
                    transferId,
                    () -> loaded.detach(
                            playerId,
                            session.sessionId(),
                            session.revision(),
                            session.serverId(),
                            restoredChecksum,
                            clock.instant()
                    ).isPresent()
            );
            if (committed.isEmpty()) {
                retainCancelledHandoffRecovery(playerId, session, loaded);
                return;
            }
            if (!committed.orElseThrow()) {
                recoveryGate.retry(playerId);
                removeRuntimeState(playerId);
                result.complete(false);
                return;
            }
            removeRuntimeState(playerId);
            recoveryGate.clear(playerId);
            handoffGaps.add(playerId);
            result.complete(true);
        } catch (RuntimeException exception) {
            sourceHandoffs.finish(playerId, transferId);
            recoveryGate.retry(playerId);
            removeRuntimeState(playerId);
            plugin.getLogger().log(Level.SEVERE, "Staff backend handoff detach failed", exception);
            result.complete(false);
        }
    }

    private void retainCancelledHandoffRecovery(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded
    ) {
        recoveryGate.retry(playerId);
        removeRuntimeState(playerId);
        try {
            loaded.recoveryRequired(
                    session.sessionId(),
                    "Staff handoff confirmation timed out or was aborted",
                    clock.instant()
            );
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.SEVERE, "Cancelled Staff handoff recovery persistence failed", exception);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        StaffSessionSnapshot appliedSession = active.get(playerId);
        StaffSessionSnapshot session = appliedSession != null
                ? appliedSession
                : pendingLocalSessions.get(playerId);

        // A normal backend disconnect is not a Staff Mode exit. Restore this backend's
        // native state before Minecraft saves the player, then release only the local
        // snapshot lease. Network Staff Mode/vanish intent remains active.
        boolean pendingLocalLease = pendingLocalSessions.containsKey(playerId);
        if (session != null
                && session.state() == StaffSessionState.ACTIVE
                && serverId.equalsIgnoreCase(session.serverId())
                && (!transitions.contains(playerId)
                        || sourceHandoffs.active(playerId)
                        || pendingLocalLease)) {
            try {
                if (restoreSavedState(player, session)) {
                    String checksum = codec.verifiedRestorationChecksum(
                            player, session.serverId(), session.snapshot(), session.checksum());
                    if (!submit(() -> detachAfterQuit(playerId, session, checksum))) {
                        plugin.getLogger().warning(
                                "Staff Mode backend detach queue was full during disconnect for " + playerId);
                    }
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(
                        Level.SEVERE,
                        "Staff Mode could not restore local state before disconnect; durable recovery remains available",
                        exception
                );
            }
        }

        removeRuntimeState(playerId);
        recoveryGate.clear(playerId);
        profileApplications.remove(playerId);
        snapshotRestorations.remove(playerId);
        pendingRankChecks.remove(playerId);
        scheduledRecoveryRetries.clear(playerId);
        storageNotReadyNotices.remove(playerId);
        handoffGaps.remove(playerId);
        unrestrictedIdentities.remove(playerId);
        toolInventoryPreferences.remove(playerId);
    }

    private void detachUnappliedLease(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            String capturedChecksum
    ) {
        if (!submit(() -> {
            try {
                loaded.detach(
                        playerId,
                        session.sessionId(),
                        session.revision(),
                        session.serverId(),
                        capturedChecksum,
                        clock.instant()
                );
            } catch (RuntimeException exception) {
                plugin.getLogger().log(
                        Level.SEVERE,
                        "Staff Mode could not detach an unapplied backend lease for " + playerId,
                        exception
                );
            } finally {
                pendingLocalSessions.remove(playerId, session);
                transitions.remove(playerId);
            }
        })) {
            pendingLocalSessions.remove(playerId, session);
            transitions.remove(playerId);
        }
    }

    private void detachAfterQuit(UUID playerId, StaffSessionSnapshot session, String restoredChecksum) {
        StaffSessionStore loaded = store.get();
        if (loaded == null) {
            plugin.getLogger().warning("Staff session storage unavailable during disconnect detach for " + playerId);
            return;
        }
        try {
            if (loaded.detach(
                    playerId,
                    session.sessionId(),
                    session.revision(),
                    session.serverId(),
                    restoredChecksum,
                    clock.instant()
            ).isEmpty()) {
                plugin.getLogger().warning("Staff Mode disconnect detach lost its ownership fence for " + playerId);
            }
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.SEVERE, "Staff Mode disconnect detach failed for " + playerId, exception);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (!protectedMode(playerId) || profileApplications.contains(playerId)) {
            return;
        }
        if (isUnrestricted(player)) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (rank == null || !StaffModeAccessPolicy.allowsGameMode(rank, event.getNewGameMode())) {
            event.setCancelled(true);
            if (!transitions.contains(playerId)) {
                // Internal restoration transitions are not staff-initiated attempts.
                // Only the requested mode is needed; actor/rank are in the audit envelope.
                logStaffAction(player, "gamemode-change-denied",
                        deniedGameModeAuditDetail(event.getNewGameMode()));
                player.sendMessage(StaffMessageStyle.style(Component.text(
                        "Your staff rank cannot use that game mode while staff mode is active."
                )));
            }
        }
    }

    static String deniedGameModeAuditDetail(GameMode requested) {
        return "requested=" + requested;
    }

    // Combat protection retains HIGHEST ownership. A successful damage audit,
    // however, must wait until other plugins' cancellation handlers have run.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || !protectedMode(player.getUniqueId())) {
            return;
        }
        if (!permitsCombatAction(isUnrestricted(player), rankForAction(player))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCompletedDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || !protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (permitsCombatAction(isUnrestricted(player), rank)) {
            audit(player, rank, "damage-received",
                    event.getCause() + " damage=" + event.getFinalDamage());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        Player actor = damageActor(event);
        if (actor == null || !protectedMode(actor.getUniqueId())) {
            return;
        }
        if (!permitsCombatAction(isUnrestricted(actor), rankForAction(actor))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCompletedDamageByEntity(EntityDamageByEntityEvent event) {
        Player actor = damageActor(event);
        if (actor == null || !protectedMode(actor.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(actor);
        if (permitsCombatAction(isUnrestricted(actor), rank)) {
            audit(actor, rank, "damage-dealt",
                    event.getEntityType() + " damage=" + event.getFinalDamage());
        }
    }

    private static Player damageActor(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player) {
            return player;
        }
        if (event.getDamager() instanceof Projectile projectile
                && projectile.getShooter() instanceof Player player) {
            return player;
        }
        return null;
    }

    static boolean permitsCombatAction(boolean unrestricted, StaffRank rank) {
        return unrestricted || StaffModeAccessPolicy.allowsCombatTesting(rank);
    }

    // Preserve HIGHEST enforcement. Only MONITOR owns successful item movement,
    // so third-party region/protection plugins cannot cause false success records.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (!protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (isStaffTool(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            audit(player, rank, "staff-tool-drop-denied", "protected staff tool");
            return;
        }
        if (!permitsInventoryMove(isUnrestricted(player), rank)) {
            event.setCancelled(true);
            audit(player, rank, "item-drop-denied", describe(event.getItemDrop().getItemStack()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCompletedDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (!protectedMode(player.getUniqueId()) || isStaffTool(event.getItemDrop().getItemStack())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (permitsInventoryMove(isUnrestricted(player), rank)) {
            audit(player, rank, "item-drop", describe(event.getItemDrop().getItemStack()));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player) || !protectedMode(player.getUniqueId())) {
            return;
        }
        if (!permitsInventoryMove(isUnrestricted(player), rankForAction(player))) {
            // Passive denied pickups intentionally have no noisy audit record.
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCompletedPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player) || !protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (permitsInventoryMove(isUnrestricted(player), rank)) {
            audit(player, rank, "item-pickup", describe(event.getItem().getItemStack()));
        }
    }

    static boolean permitsInventoryMove(boolean unrestricted, StaffRank rank) {
        StaffDutyTier tier = StaffDutyTier.of(rank);
        return unrestricted || (tier != null && tier != StaffDutyTier.HELPER);
    }

    // Orbs must remain in the world while the player is invisible or working from
    // a temporary staff inventory/XP profile.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickupExperience(PlayerPickupExperienceEvent event) {
        if (blocksPassiveExperience(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onExperienceChange(PlayerExpChangeEvent event) {
        if (blocksPassiveExperience(event.getPlayer().getUniqueId())) {
            event.setAmount(0);
        }
    }

    private boolean blocksPassiveExperience(UUID playerId) {
        return protectedMode(playerId) || Boolean.TRUE.equals(vanishedLookup.apply(playerId));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (isStaffTool(event.getMainHandItem()) || isStaffTool(event.getOffHandItem())
                || !permitsInventoryMove(isUnrestricted(player), rank)) {
            event.setCancelled(true);
            audit(player, rank, "inventory-swap-hands-denied",
                    describe(event.getMainHandItem()) + " <-> " + describe(event.getOffHandItem()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCompletedSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (permitsInventoryMove(isUnrestricted(player), rank)) {
            audit(player, rank, "inventory-swap-hands",
                    describe(event.getMainHandItem()) + " <-> " + describe(event.getOffHandItem()));
        }
    }

    /**
     * The world listener owns permitted edits to the protected top inventory.
     * Generic inventory auditing owns ordinary player-inventory interactions.
     * Neither check changes the inventory permission or cancellation decision.
     */
    private boolean dedicatedContainerAuditOwner(Player player, boolean unrestricted, Inventory top) {
        return active.containsKey(player.getUniqueId())
                && StaffModeWorldInteractionListener.isProtectedContainerInventory(top)
                && StaffModeWorldInteractionListener.shouldAuditCompletedContainerEdit(
                        unrestricted, dutyTier(player));
    }

    private boolean dedicatedContainerClickAuditOwner(Player player, boolean unrestricted,
                                                       InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        return dedicatedContainerAuditOwner(player, unrestricted, top)
                && StaffModeWorldInteractionListener.shouldAuditCompletedContainerClick(
                        event.getAction(), event.getRawSlot(), top.getSize());
    }

    private boolean dedicatedContainerDragAuditOwner(Player player, boolean unrestricted,
                                                      InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        return dedicatedContainerAuditOwner(player, unrestricted, top)
                && StaffModeWorldInteractionListener.touchesProtectedContainerSlot(
                        event.getRawSlots(), top.getSize());
    }

    static boolean shouldAuditGenericInventoryClick(InventoryAction action,
                                                     boolean dedicatedContainerOwner) {
        return action != null && action != InventoryAction.NOTHING && !dedicatedContainerOwner;
    }

    // HELPER/unknown denied container interactions are already owned by the world listener.
    // MOD (in exceptional Ender Chest views) and ADMIN need a distinct denied edit record
    // when StaffModeAccessPolicy blocks their Ender Chest mutation at this handler.
    static boolean shouldAuditDeniedEnderChestEdit(
            StaffRank rank, boolean enderChestView, boolean meaningfulContainerAttempt) {
        return enderChestView
                && meaningfulContainerAttempt
                && StaffModeAccessPolicy.blocksEnderChestMutation(rank)
                && !StaffModeWorldInteractionPolicy.blocksContainerEdit(StaffDutyTier.of(rank));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        int hotbarButton = event.getHotbarButton();
        boolean hotbarStaffTool = hotbarButton >= 0 && hotbarButton < 9
                && isStaffTool(player.getInventory().getItem(hotbarButton));
        if (StaffModeAccessPolicy.blocksStaffToolTransfer(
                event.getClick(), isStaffTool(event.getCurrentItem()),
                isStaffTool(event.getCursor()), hotbarStaffTool,
                isStaffTool(player.getInventory().getItemInOffHand()))
                && !permitsToolRearrangement(player, event)) {
            event.setCancelled(true);
            return;
        }
        boolean ender = event.getView().getTopInventory().getType() == InventoryType.ENDER_CHEST;
        if (isUnrestricted(player)) {
            // Permitted edits are audited at MONITOR after other cancellation handlers.
            return;
        }
        if (rank == null || StaffModeAccessPolicy.blocksInventoryMutation(rank, ender)) {
            if (rank != null && permitsToolRearrangement(player, event)) {
                return;
            }
            event.setCancelled(true);
            int topSize = event.getView().getTopInventory().getSize();
            StaffDutyTier deniedTier = StaffDutyTier.of(rank);
            boolean protectedTop = StaffModeWorldInteractionListener.isProtectedContainerInventory(
                    event.getView().getTopInventory());
            if (shouldAuditDeniedEnderChestEdit(rank, ender,
                    StaffModeWorldInteractionListener.shouldAuditDeniedContainerClick(
                            event.getAction(), event.getRawSlot(), topSize))) {
                audit(player, rank, "ender-chest-edit-denied",
                        "click=" + event.getClick() + " action=" + event.getAction()
                                + " raw-slot=" + event.getRawSlot());
            } else if (StaffModeWorldInteractionListener.shouldAuditDeniedPlayerInventoryClick(
                    deniedTier, event.getAction(), event.getRawSlot(), topSize, protectedTop)
                    || (ender && rank != null && StaffModeAccessPolicy.blocksEnderChestMutation(rank)
                            && deniedTier != StaffDutyTier.HELPER
                            && StaffModeWorldInteractionListener.shouldAuditDeniedEnderLowerClick(
                                    event.getAction(), event.getRawSlot(), topSize))) {
                audit(player, rank, "inventory-edit-denied",
                        "click=" + event.getClick() + " action=" + event.getAction()
                                + " raw-slot=" + event.getRawSlot());
            }
            return;
        }
        // Allowed clicks are recorded by onCompletedInventoryClick, not here.
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (isStaffTool(event.getOldCursor()) && !permitsToolDrag(player, event)) {
            event.setCancelled(true);
            return;
        }
        boolean ender = event.getView().getTopInventory().getType() == InventoryType.ENDER_CHEST;
        if (isUnrestricted(player)) {
            // Permitted edits are audited at MONITOR after other cancellation handlers.
            return;
        }
        if (rank == null
                || StaffModeAccessPolicy.blocksInventoryMutation(rank, ender)
                || (isStaffTool(event.getOldCursor()) && !permitsToolDrag(player, event))) {
            if (rank != null && permitsToolDrag(player, event)) {
                return;
            }
            event.setCancelled(true);
            int topSize = event.getView().getTopInventory().getSize();
            StaffDutyTier deniedTier = StaffDutyTier.of(rank);
            boolean topTouched = StaffModeWorldInteractionListener.touchesProtectedContainerSlot(
                    event.getRawSlots(), topSize);
            if (shouldAuditDeniedEnderChestEdit(rank, ender, topTouched)) {
                audit(player, rank, "ender-chest-edit-denied",
                        "drag affected-slots=" + event.getRawSlots().size());
            } else if (StaffModeWorldInteractionListener.shouldAuditDeniedPlayerInventoryDrag(
                    deniedTier, event.getRawSlots(), topSize,
                    StaffModeWorldInteractionListener.isProtectedContainerInventory(
                            event.getView().getTopInventory()))
                    || (ender && rank != null && StaffModeAccessPolicy.blocksEnderChestMutation(rank)
                            && deniedTier != StaffDutyTier.HELPER
                            && !topTouched && !event.getRawSlots().isEmpty())) {
                audit(player, rank, "inventory-edit-denied",
                        "drag affected-slots=" + event.getRawSlots().size());
            }
            return;
        }
        // Allowed drags are recorded by onCompletedInventoryDrag, not here.
    }

    static boolean shouldAuditCompletedGenericInventoryEdit(boolean unrestricted,
                                                            StaffRank rank, boolean enderChestView) {
        if (unrestricted) {
            return true;
        }
        if (rank == null || StaffModeAccessPolicy.blocksInventoryMutation(rank, enderChestView)) {
            return false;
        }
        StaffDutyTier tier = StaffDutyTier.of(rank);
        return tier == StaffDutyTier.MOD || tier == StaffDutyTier.DEVELOPER || tier == StaffDutyTier.ADMIN;
    }

    // Generic inventory edits have the same final-state guarantee as completed
    // protected-container edits. The existing owner filter prevents duplicate
    // inventory-edit/container-edit records for one successful mutation.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCompletedInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        boolean unrestricted = isUnrestricted(player);
        boolean ender = event.getView().getTopInventory().getType() == InventoryType.ENDER_CHEST;
        if (shouldAuditCompletedGenericInventoryEdit(unrestricted, rank, ender)
                && shouldAuditGenericInventoryClick(event.getAction(),
                        dedicatedContainerClickAuditOwner(player, unrestricted, event))) {
            audit(player, rank, INVENTORY_EDIT_ACTION,
                    event.getClick() + " container=" + event.getView().getTopInventory().getType()
                            + " item=" + describe(event.getCurrentItem()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCompletedInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !protectedMode(player.getUniqueId())) {
            return;
        }
        StaffRank rank = rankForAction(player);
        boolean unrestricted = isUnrestricted(player);
        boolean ender = event.getView().getTopInventory().getType() == InventoryType.ENDER_CHEST;
        if (shouldAuditCompletedGenericInventoryEdit(unrestricted, rank, ender)
                && !dedicatedContainerDragAuditOwner(player, unrestricted, event)) {
            audit(player, rank, INVENTORY_EDIT_ACTION,
                    "drag container=" + event.getView().getTopInventory().getType()
                            + " cursor=" + describe(event.getOldCursor()));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player) || !protectedMode(player.getUniqueId())
                || event.getInventory().getType() != InventoryType.ENDER_CHEST) {
            return;
        }
        if (isUnrestricted(player)) {
            return;
        }
        StaffRank rank = rankForAction(player);
        if (rank == null || StaffModeAccessPolicy.blocksEnderChestOpen(rank)) {
            event.setCancelled(true);
            if (rank != null) {
                player.sendMessage(StaffMessageStyle.style(Component.text(
                        "Ender chest access is unavailable at your staff rank while in staff mode."
                )));
            }
        }
    }

    StaffToolResolution resolveTool(Player player, ItemStack item, int heldSlot) {
        if (item == null || !item.hasItemMeta()) {
            return StaffToolResolution.untagged();
        }
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        String id = data.get(staffToolKey, PersistentDataType.STRING);
        if (id == null) {
            return StaffToolResolution.untagged();
        }
        StaffToolDefinition tool = StaffToolDefinition.fromId(id).orElse(null);
        if (tool == null) {
            return StaffToolResolution.tagged(null, StaffToolSessionPolicy.Status.UNKNOWN_TOOL);
        }
        UUID playerId = player.getUniqueId();
        String activeToken = active.containsKey(playerId) && !transitions.contains(playerId)
                ? toolSessions.get(playerId)
                : null;
        StaffRank rank = activeToken == null ? null : rankForAction(player);
        StaffToolSessionPolicy.Status status = StaffToolSessionPolicy.validate(
                playerId,
                activeToken,
                heldSlot,
                tool,
                new StaffToolSessionPolicy.ItemContext(item.getType(), toolLayout.slot(tool)),
                data.get(staffToolOwnerKey, PersistentDataType.STRING),
                data.get(staffToolSessionKey, PersistentDataType.STRING),
                rank
        );
        return StaffToolResolution.tagged(tool, status);
    }

    boolean authorizedForTool(Player player, StaffToolDefinition tool) {
        UUID playerId = player.getUniqueId();
        if (transitions.contains(playerId)) {
            return false;
        }
        boolean activeSession = active.containsKey(playerId);
        boolean unrestricted = isUnrestricted(player);
        if (!activeSession && !unrestricted) {
            return false;
        }
        StaffRank rank = activeSession
                ? rankForAction(player)
                : PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        return rank != null && !transitions.contains(playerId) && tool.availableFor(rank);
    }

    private StaffRank rankForAction(Player player) {
        UUID playerId = player.getUniqueId();
        if (transitions.contains(playerId)) {
            return null;
        }
        StaffRank cachedRank = ranks.get(playerId);
        StaffRank liveRank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        StaffModeRankReconciliationPolicy.Action action =
                StaffModeRankReconciliationPolicy.decide(cachedRank, liveRank);
        if (action == StaffModeRankReconciliationPolicy.Action.NONE) {
            return liveRank;
        }
        beginRankReconciliation(playerId, action);
        return null;
    }

    private void reconcileActiveRank(Player player) {
        UUID playerId = player.getUniqueId();
        if (!active(playerId) || transitions.contains(playerId)) {
            return;
        }
        StaffRank cachedRank = ranks.get(playerId);
        StaffRank liveRank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        StaffModeRankReconciliationPolicy.Action action =
                StaffModeRankReconciliationPolicy.decide(cachedRank, liveRank);
        if (action != StaffModeRankReconciliationPolicy.Action.NONE) {
            beginRankReconciliation(playerId, action);
        } else if (liveRank != null && liveRank.canUseStaffMode()
                && player.getGameMode() == GameMode.SURVIVAL && !player.getAllowFlight()) {
            // Other join, world, or gamemode listeners can clear survival flight after profile application.
            // Leave staff who deliberately landed alone while they still have the ability to fly.
            player.setAllowFlight(true);
            if (!player.isFlying()) {
                player.setFlying(true);
            }
        }
    }

    boolean toggleSpectator(Player player) {
        if (!authorityActive(player.getUniqueId()) || !authorizedForTool(player, StaffToolDefinition.SPECTATE)
                || !player.hasPermission(StaffToolDefinition.SPECTATE.permission())) {
            return false;
        }
        GameMode target = player.getGameMode() == GameMode.SPECTATOR ? GameMode.SURVIVAL : GameMode.SPECTATOR;
        player.setGameMode(target);
        if (player.getGameMode() != target) {
            return false;
        }
        player.setAllowFlight(true);
        player.setFlying(true);
        return true;
    }

    private void beginRankReconciliation(
            UUID playerId,
            StaffModeRankReconciliationPolicy.Action action
    ) {
        if (action == StaffModeRankReconciliationPolicy.Action.NONE
                || !active(playerId)
                || !transitions.add(playerId)) {
            return;
        }
        if (action == StaffModeRankReconciliationPolicy.Action.EXIT_SESSION) {
            message(playerId, STAFF_MODE_RANK_REQUIRED_MESSAGE);
            beginDurableExit(playerId, "Staff rank removal");
            return;
        }
        onEntity(playerId, this::applyLiveRankProfile);
    }

    private void applyLiveRankProfile(Player player) {
        UUID playerId = player.getUniqueId();
        if (!active(playerId)) {
            transitions.remove(playerId);
            return;
        }
        StaffRank cachedRank = ranks.get(playerId);
        StaffRank liveRank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        StaffModeRankReconciliationPolicy.Action action =
                StaffModeRankReconciliationPolicy.decide(cachedRank, liveRank);
        if (action == StaffModeRankReconciliationPolicy.Action.NONE) {
            transitions.remove(playerId);
            return;
        }
        if (action == StaffModeRankReconciliationPolicy.Action.EXIT_SESSION) {
            message(playerId, STAFF_MODE_RANK_REQUIRED_MESSAGE);
            beginDurableExit(playerId, "Staff rank removal");
            return;
        }
        try {
            applyStaffState(player, liveRank, true);
            ranks.put(playerId, liveRank);
            transitions.remove(playerId);
            presenceListener.accept(playerId);
            player.sendMessage(StaffMessageStyle.style(Component.text("Your active staff-mode profile was updated for your current rank.")));
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.SEVERE, "Staff rank profile reconciliation failed", exception);
            message(playerId, "Your staff rank changed, but the new profile could not be applied; restoring your saved state.");
            beginDurableExit(playerId, "Staff rank profile reconciliation failure");
        }
    }

    private void beginDurableExit(UUID playerId, String operation) {
        if (!submit(() -> {
            StaffSessionStore loaded = store.get();
            if (loaded == null) {
                transitions.remove(playerId);
                message(playerId, "Staff session storage is unavailable; exit failed safely.");
                return;
            }
            StaffSessionSnapshot session;
            try {
                session = loaded.beginExit(playerId, clock.instant()).orElse(null);
            } catch (RuntimeException exception) {
                transitions.remove(playerId);
                plugin.getLogger().log(Level.SEVERE, operation + " transition failed", exception);
                message(playerId, "Staff mode exit could not begin safely.");
                return;
            }
            if (session == null) {
                transitions.remove(playerId);
                message(playerId, "No active staff session was found.");
                return;
            }
            restoreAndVerify(playerId, session, loaded, StaffModeLifecycleAudit.exitReason(operation));
        })) {
            transitions.remove(playerId);
            message(playerId, "The bounded work queue is full; staff mode exit did not start.");
        }
    }

    private void restoreAndVerify(UUID playerId, StaffSessionSnapshot session, StaffSessionStore loaded) {
        restoreAndVerify(playerId, session, loaded, "recovery");
    }

    private void restoreAndVerify(UUID playerId, StaffSessionSnapshot session,
                                  StaffSessionStore loaded, String reason) {
        Object restorationAttempt = recoveryGate.ensureAttempt(playerId);
        if (restorationAttempt == null) {
            return;
        }
        onRecoveryEntity(playerId, restorationAttempt, player -> {
            try {
                ExitAuditContext exitAudit = captureExitAudit(playerId, player);
                if (!restoreSavedState(player, session)) {
                    recoveryGate.retry(playerId, restorationAttempt);
                    submit(() -> loaded.recoveryRequired(
                            session.sessionId(), "Original location could not be restored", clock.instant()
                    ));
                    player.sendMessage(StaffMessageStyle.style(Component.text("Restoration could not complete; recovery remains pending.")));
                    return;
                }
                String restoredChecksum = codec.verifiedRestorationChecksum(
                        player, session.serverId(), session.snapshot(), session.checksum());
                if (!submit(() -> completeRestoration(
                        playerId, session, loaded, restoredChecksum, exitAudit, reason, restorationAttempt))) {
                    retainRecoveryAfterRuntimeExit(playerId);
                    player.sendMessage(StaffMessageStyle.style(Component.text(
                            "State was restored, but durable verification is still pending; contact an administrator."
                    )));
                }
            } catch (RuntimeException exception) {
                recoveryGate.retry(playerId, restorationAttempt);
                submit(() -> loaded.recoveryRequired(
                        session.sessionId(), "Runtime restoration failure", clock.instant()
                ));
                plugin.getLogger().log(Level.SEVERE, "Staff state restoration failed", exception);
                player.sendMessage(StaffMessageStyle.style(Component.text("Restoration failed safely; your original snapshot remains durable.")));
            }
        });
    }

    private boolean restoreSavedState(Player player, StaffSessionSnapshot session) {
        if (!serverId.equals(session.serverId())) {
            throw new IllegalStateException(
                    "refusing to restore staff snapshot owned by backend " + session.serverId()
            );
        }
        if (!codec.checksum(session.snapshot()).equals(session.checksum())) {
            throw new IllegalStateException("saved staff snapshot integrity check failed");
        }
        UUID playerId = player.getUniqueId();
        profileApplications.add(playerId);
        snapshotRestorations.add(playerId);
        try {
            removeStaffTools(player);
            if (player.getGameMode() == GameMode.SPECTATOR) {
                player.setSpectatorTarget(null);
            }
            return codec.restore(player, session.snapshot());
        } finally {
            snapshotRestorations.remove(playerId);
            profileApplications.remove(playerId);
        }
    }

    private record ExitAuditContext(UUID playerId, String playerName, StaffRank rank,
                                    boolean vanished, boolean previouslyActive) {
    }

    private ExitAuditContext captureExitAudit(UUID playerId, Player player) {
        String playerName;
        try {
            playerName = player.getName();
        } catch (RuntimeException exception) {
            playerName = "?";
        }
        boolean vanished;
        try {
            vanished = Boolean.TRUE.equals(vanishedLookup.apply(playerId));
        } catch (RuntimeException exception) {
            vanished = false;
        }
        StaffRank rank = ranks.get(playerId);
        if (rank == null) {
            rank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        }
        return new ExitAuditContext(playerId, playerName, rank,
                vanished, active.containsKey(playerId));
    }

    private void logCommittedExit(ExitAuditContext exitAudit, UUID sessionId, String reason) {
        net.enthusia.staff.paper.audit.StaffActionLogger logger = actionLogger;
        if (logger == null) {
            return;
        }
        // The player and Bukkit state were captured on the entity scheduler before restore.
        // This callback runs on the bounded persistence worker only after completeExit succeeds.
        try {
            logger.recordStaffAction(exitAudit.playerId(), exitAudit.playerName(), exitAudit.rank(),
                    exitAudit.vanished(), false, "staff-mode-exited",
                    StaffModeLifecycleAudit.detail(sessionId,
                            exitAudit.previouslyActive() ? "local-session" : "recovered-session",
                            reason));
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Confirmed staff-mode exit audit failed", exception);
        }
    }

    private void completeRestoration(
            UUID playerId,
            StaffSessionSnapshot session,
            StaffSessionStore loaded,
            String restoredChecksum,
            ExitAuditContext exitAudit,
            String reason,
            Object restorationAttempt
    ) {
        boolean closed;
        try {
            closed = loaded.completeExit(session.sessionId(), restoredChecksum, clock.instant());
        } catch (RuntimeException exception) {
            retainRecoveryAfterRuntimeExit(playerId);
            plugin.getLogger().log(Level.SEVERE, "Staff session closure verification failed", exception);
            safeMessage(playerId, "State was restored, but durable closure verification failed; contact an administrator.");
            return;
        }
        if (!closed) {
            retainRecoveryAfterRuntimeExit(playerId);
            safeMessage(playerId, "State was restored, but checksum verification requires administrator review.");
            return;
        }
        logCommittedExit(exitAudit, session.sessionId(), reason);
        if (recoveryGate.withAttempt(playerId, restorationAttempt,
                () -> closedToolCleanups.put(playerId, session.sessionId()))) {
            finishVerifiedExit(playerId, session, restorationAttempt);
        }
    }

    private void finishVerifiedExit(UUID playerId, StaffSessionSnapshot session, Object restorationAttempt) {
        onEntity(playerId, player -> finishVerifiedExitOnEntity(playerId, session, player, restorationAttempt),
                () -> recoveryGate.retry(playerId, restorationAttempt), exception -> {
                    recoveryGate.retry(playerId, restorationAttempt);
                    plugin.getLogger().log(Level.SEVERE, "Closed Staff tool cleanup could not be scheduled", exception);
                });
    }

    private void finishVerifiedExitOnEntity(UUID playerId, StaffSessionSnapshot session, Player player,
                                            Object restorationAttempt) {
        try {
            boolean completed = recoveryGate.complete(playerId, restorationAttempt, () -> {
                if (!ownsClosingSession(playerId, session.sessionId())) {
                    return false;
                }
                // Original bytes and checksum were restored and durably verified first.
                // The durable snapshot stays unchanged. Repair only an identifiable legacy profile.
                repairLegacyInvulnerability(player);
                removeStaffTools(player);
                removeCompletedRuntimeState(playerId);
                return true;
            });
            if (completed) {
                notifyRuntimeExit(playerId);
                safeMessage(playerId, "Staff mode exited; your exact saved state was restored and verified.");
            }
        } catch (RuntimeException exception) {
            recoveryGate.retry(playerId, restorationAttempt);
            plugin.getLogger().log(Level.SEVERE, "Closed Staff tool cleanup failed", exception);
        }
    }

    private boolean ownsClosingSession(UUID playerId, UUID sessionId) {
        StaffSessionSnapshot applied = active.get(playerId);
        StaffSessionSnapshot pending = pendingLocalSessions.get(playerId);
        return transitions.contains(playerId)
                && (applied != null || pending != null)
                && (applied == null || applied.sessionId().equals(sessionId))
                && (pending == null || pending.sessionId().equals(sessionId));
    }

    private void retainRecoveryAfterRuntimeExit(UUID playerId) {
        recoveryGate.retry(playerId);
        removeRuntimeState(playerId);
        handoffGaps.remove(playerId);
        try {
            exitListener.accept(playerId);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Post-exit staff-mode cleanup callback failed", exception);
        }
    }

    private void completeRuntimeExit(UUID playerId) {
        removeCompletedRuntimeState(playerId);
        recoveryGate.clear(playerId);
        notifyRuntimeExit(playerId);
    }

    private void removeCompletedRuntimeState(UUID playerId) {
        removeRuntimeState(playerId);
        scheduledRecoveryRetries.clear(playerId);
        handoffGaps.remove(playerId);
    }

    private void notifyRuntimeExit(UUID playerId) {
        try {
            exitListener.accept(playerId);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Post-exit staff-mode cleanup callback failed", exception);
        }
    }

    private void failEntry(UUID playerId) {
        pendingLocalSessions.remove(playerId);
        transitions.remove(playerId);
        abandonHandoffGap(playerId);
    }

    private void abandonHandoffGap(UUID playerId) {
        if (!handoffGaps.remove(playerId)) {
            return;
        }
        try {
            exitListener.accept(playerId);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Post-handoff staff-mode cleanup callback failed", exception);
        }
    }

    private void removeRuntimeState(UUID playerId) {
        closedToolCleanups.remove(playerId);
        active.remove(playerId);
        pendingLocalSessions.remove(playerId);
        ranks.remove(playerId);
        toolSessions.remove(playerId);
        try {
            presenceListener.accept(playerId);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Staff presence callback failed", exception);
        }
    }

    /** Clear protection from old profiles only at an inactive or restored-state boundary. */
    private boolean repairLegacyInvulnerability(Player player) {
        try {
            if (isUnrestricted(player) || !StaffInvulnerabilityFlag.read(player)) {
                return false;
            }
            // Collision and pickup can reset during reconnect even when Paper retains invulnerability.
            boolean oldProfile = !player.isCollidable() && !player.getCanPickupItems();
            if (!oldProfile && !hasLegacyStaffProtectionContext(player)) {
                return false;
            }
            player.setInvulnerable(false);
            if (oldProfile) {
                clearLegacyMovementFlags(player);
            }
            plugin.getLogger().warning("Cleared leaked Staff Mode invulnerability for " + player.getUniqueId());
            logStaffAction(player, "staff-state-leak-repaired", "legacy invulnerability cleared");
            return true;
        } catch (RuntimeException exception) {
            // An unavailable stored flag must never retain the surrounding recovery fence.
            plugin.getLogger().log(Level.FINE, "Could not repair legacy Staff Mode protection", exception);
            return false;
        }
    }

    private boolean hasLegacyStaffProtectionContext(Player player) {
        StaffRank rank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        return (rank != null && !permitsCombatAction(false, rank))
                || isStaffTool(player.getItemOnCursor())
                || Arrays.stream(player.getInventory().getContents()).anyMatch(this::isStaffTool);
    }

    private static void clearLegacyMovementFlags(Player player) {
        player.setCollidable(true);
        player.setCanPickupItems(true);
        GameMode mode = player.getGameMode();
        if (player.getAllowFlight() && (mode == GameMode.SURVIVAL || mode == GameMode.ADVENTURE)) {
            player.setFlying(false);
            player.setAllowFlight(false);
        }
    }

    private void applyStaffState(Player player, StaffRank rank, boolean preserveAllowedGameMode) {
        UUID playerId = player.getUniqueId();
        boolean unrestricted = isUnrestricted(player);
        GameMode targetGameMode = unrestricted
                ? unrestrictedEntryGameMode(player.getGameMode())
                : preserveAllowedGameMode
                        ? StaffModeAccessPolicy.reconciledGameMode(rank, player.getGameMode())
                        : StaffModeAccessPolicy.initialGameMode(rank);
        profileApplications.add(playerId);
        String toolSession = UUID.randomUUID().toString();
        toolSessions.put(playerId, toolSession);
        try {
            clearStaffToolCursor(player);
            player.closeInventory();
            player.getInventory().clear();
            player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
            player.setLevel(0);
            player.setExp(0);
            player.setTotalExperience(0);
            player.setFoodLevel(20);
            player.setSaturation(20);
            player.setExhaustion(0);
            org.bukkit.attribute.AttributeInstance maximumHealth = player.getAttribute(Attribute.MAX_HEALTH);
            if (maximumHealth == null) {
                throw new IllegalStateException("player maximum-health attribute is unavailable");
            }
            player.setHealth(maximumHealth.getValue());
            player.setFireTicks(0);
            player.setFallDistance(0);
            boolean unrestrictedInteraction = unrestricted || rank == StaffRank.DEVELOPER;
            // onDamage enforces Staff Mode immunity without persisting it into playerdata.
            if (unrestrictedInteraction) {
                player.setInvulnerable(false);
            }
            player.setCollidable(unrestrictedInteraction);
            player.setCanPickupItems(unrestrictedInteraction);
            gameModeTransitionGuardBegin.accept(playerId);
            try {
                player.setGameMode(targetGameMode);
            } finally {
                gameModeTransitionGuardEnd.accept(playerId);
            }
            if (player.getGameMode() != targetGameMode) {
                throw new IllegalStateException("staff game mode transition was rejected");
            }
            player.setAllowFlight(true);
            player.setFlying(true);
            if (toolInventoryEnabled(playerId)) {
                installStaffTools(player, rank, toolSession);
            }
            player.updateInventory();
        } finally {
            profileApplications.remove(playerId);
        }
    }

    private boolean protectedMode(UUID playerId) {
        return active.containsKey(playerId) || transitions.contains(playerId) || handoffGaps.contains(playerId);
    }

    /**
     * Prevent passive farmland damage during any staff-mode transition or while
     * vanished, even for unrestricted technical staff. This does not change
     * ordinary block-edit permissions.
     */
    public boolean protectsFarmland(UUID playerId) {
        return protectedMode(playerId) || Boolean.TRUE.equals(vanishedLookup.apply(playerId));
    }

    public boolean isUnrestricted(Player player) {
        if (player == null) {
            return false;
        }
        UUID playerId = player.getUniqueId();
        boolean unrestricted = player.hasPermission(UNRESTRICTED_PERMISSION);
        if (unrestricted) {
            unrestrictedIdentities.add(playerId);
        } else {
            unrestrictedIdentities.remove(playerId);
        }
        return unrestricted;
    }

    public boolean toolInventoryEnabled(UUID playerId) {
        return toolInventoryPreferences.getOrDefault(playerId, true);
    }

    public void toggleToolInventory(Player player) {
        java.util.Objects.requireNonNull(player, "player");
        UUID playerId = player.getUniqueId();
        if (transitioning(playerId)) {
            player.sendMessage(StaffMessageStyle.warning(
                    "Wait for the current Staff Mode transition to finish before toggling the Staff inventory."
            ));
            return;
        }
        StaffRank rank = PaperStaffRankResolver.resolve(player::hasPermission).orElse(null);
        if (rank == null) {
            player.sendMessage(StaffMessageStyle.error(
                    "An explicit EnthusiaStaff rank is required before changing Staff inventory mode."
            ));
            return;
        }
        if (!toolPreferenceWrites.add(playerId)) {
            player.sendMessage(StaffMessageStyle.warning(
                    "Your Staff inventory preference is already being saved."
            ));
            return;
        }
        if (!submit(() -> {
            try {
                StaffPreferenceStore loaded = preferences.get();
                if (loaded == null) {
                    throw new IllegalStateException("staff preference storage is not ready");
                }
                boolean current = loaded.toolInventoryEnabled(playerId)
                        .orElse(toolInventoryPreferences.getOrDefault(playerId, true));
                boolean next = !current;
                loaded.setToolInventoryEnabled(playerId, next, clock.instant());
                onEntity(playerId, live -> applyToolInventoryPreference(live, rank, next));
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.SEVERE, "Staff inventory preference update failed", exception);
                safeMessage(playerId, "Your Staff inventory preference could not be saved.");
            } finally {
                toolPreferenceWrites.remove(playerId);
            }
        })) {
            toolPreferenceWrites.remove(playerId);
            player.sendMessage(StaffMessageStyle.error(
                    "The bounded work queue is full; your Staff inventory preference was not changed."
            ));
        }
    }

    private void applyToolInventoryPreference(Player player, StaffRank rank, boolean enabled) {
        UUID playerId = player.getUniqueId();
        toolInventoryPreferences.put(playerId, enabled);
        if (authorityActive(playerId)) {
            clearStaffToolCursor(player);
            player.closeInventory();
            player.getInventory().clear();
            if (enabled) {
                String toolSession = UUID.randomUUID().toString();
                toolSessions.put(playerId, toolSession);
                installStaffTools(player, rank, toolSession);
            } else {
                toolSessions.remove(playerId);
            }
            player.updateInventory();
        }
        String state = enabled ? "enabled" : "disabled";
        String nextUse = authorityActive(playerId)
                ? ""
                : " It will be used the next time you enter Staff Mode.";
        player.sendMessage(StaffMessageStyle.style(Component.text(
                "Staff inventory " + state + "." + nextUse
        )));
    }

    private void rememberToolInventoryPreference(UUID playerId) {
        StaffPreferenceStore loaded = preferences.get();
        boolean enabled = true;
        if (loaded != null) {
            enabled = loaded.toolInventoryEnabled(playerId).orElse(true);
        }
        toolInventoryPreferences.put(playerId, enabled);
    }

    static GameMode unrestrictedEntryGameMode(GameMode current) {
        return current == GameMode.CREATIVE || current == GameMode.SPECTATOR
                ? current
                : GameMode.CREATIVE;
    }

    private void installStaffTools(Player player, StaffRank rank, String toolSession) {
        UUID playerId = player.getUniqueId();
        for (StaffToolDefinition tool : StaffToolDefinition.values()) {
            if (tool.availableFor(rank)) {
                player.getInventory().setItem(toolLayout.slot(tool), item(playerId, toolSession, tool));
            }
        }
    }

    private void sendInventoryEntryMessage(Player player) {
        boolean enabled = toolInventoryEnabled(player.getUniqueId());
        boolean frontier = FrontierStaffPresentation.appliesTo(serverId);
        Component message = Component.text(
                        enabled
                                ? "You have entered Staff Mode with the Staff inventory. "
                                : "You have entered Staff Mode with an empty inventory. ",
                        frontier ? FrontierStaffPresentation.PARCHMENT
                                : enabled ? NamedTextColor.GREEN : NamedTextColor.GRAY
                )
                .append(Component.text("[Toggle inventory]", frontier
                                ? FrontierStaffPresentation.GOLD : StaffMessageStyle.THEME_COPPER)
                        .clickEvent(ClickEvent.runCommand("/staff inventory"))
                        .hoverEvent(HoverEvent.showText(Component.text(
                                enabled ? "Use an empty Staff inventory" : "Restore the Staff tools inventory"
                        ))));
        player.sendMessage(staffModeNotice(message));
    }

    private Component staffModeNotice(Component message) {
        return FrontierStaffPresentation.appliesTo(serverId)
                ? FrontierStaffPresentation.notice("Staff Mode", message)
                : message;
    }

    private ItemStack item(UUID playerId, String toolSession, StaffToolDefinition tool) {
        ItemStack item = ItemStack.of(tool.material());
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(tool.displayName()));
        meta.lore(List.of(Component.text(tool.description(), NamedTextColor.GRAY)));
        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(staffToolKey, PersistentDataType.STRING, tool.id());
        data.set(staffToolOwnerKey, PersistentDataType.STRING, playerId.toString());
        data.set(staffToolSessionKey, PersistentDataType.STRING, toolSession);
        item.setItemMeta(meta);
        return item;
    }

    boolean permitsToolRearrangement(Player player, InventoryClickEvent event) {
        if (!authorityActive(player.getUniqueId())) {
            return false;
        }
        boolean tagged = isStaffTool(event.getCurrentItem()) || isStaffTool(event.getCursor());
        int hotbar = event.getHotbarButton();
        if (hotbar >= 0 && hotbar < 9) {
            tagged |= isStaffTool(player.getInventory().getItem(hotbar));
        }
        if (!tagged || (isStaffTool(event.getCurrentItem())
                && !currentSessionTool(player, event.getCurrentItem()))
                || (isStaffTool(event.getCursor())
                && !currentSessionTool(player, event.getCursor()))
                || (hotbar >= 0 && hotbar < 9
                && isStaffTool(player.getInventory().getItem(hotbar))
                && !currentSessionTool(player, player.getInventory().getItem(hotbar)))) {
            return false;
        }
        return StaffToolMovePolicy.safeClick(event.getView().getTopInventory().getType().name(),
                event.getView().getTopInventory().getSize(), event.getRawSlot(),
                event.getClick(), event.getAction(), tagged);
    }

    boolean permitsToolDrag(Player player, InventoryDragEvent event) {
        return authorityActive(player.getUniqueId())
                && currentSessionTool(player, event.getOldCursor())
                && StaffToolMovePolicy.safeDrag(event.getView().getTopInventory().getType().name(),
                        event.getView().getTopInventory().getSize(), event.getRawSlots(), true);
    }

    private boolean currentSessionTool(Player player, ItemStack item) {
        if (!isStaffTool(item)) {
            return false;
        }
        PersistentDataContainer data = item.getItemMeta().getPersistentDataContainer();
        String owner = data.get(staffToolOwnerKey, PersistentDataType.STRING);
        String session = data.get(staffToolSessionKey, PersistentDataType.STRING);
        String id = data.get(staffToolKey, PersistentDataType.STRING);
        StaffToolDefinition tool = StaffToolDefinition.fromId(id).orElse(null);
        StaffRank rank = rankForAction(player);
        String activeToken = toolSessions.get(player.getUniqueId());
        return activeToken != null && activeToken.equals(session)
                && player.getUniqueId().toString().equals(owner)
                && tool != null && tool.availableFor(rank) && item.getType() == tool.material();
    }

    private boolean isStaffTool(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(staffToolKey, PersistentDataType.STRING);
    }

    private void clearStaffToolCursor(Player player) {
        // Inventory close, mode exit and tool-layout refresh must never deposit a
        // tagged session tool left on the cursor into a restored or foreign inventory.
        // Ordinary items on the cursor remain untouched.
        if (isStaffTool(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }

    private void removeStaffTools(Player player) {
        clearStaffToolCursor(player);
        ItemStack[] contents = player.getInventory().getContents();
        for (int index = 0; index < contents.length; index++) {
            if (isStaffTool(contents[index])) {
                player.getInventory().setItem(index, null);
            }
        }
        if (isStaffTool(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }

    public static StaffRank rank(Player player) {
        return PaperStaffRankResolver.resolve(player::hasPermission).orElseThrow(() ->
                new IllegalStateException("An explicit EnthusiaStaff rank is required"));
    }

    private boolean submit(Runnable operation) {
        try {
            workers.execute(operation);
            return true;
        } catch (RejectedExecutionException exception) {
            plugin.getLogger().warning("Staff session operation skipped because the bounded queue is full");
            return false;
        }
    }

    private void message(UUID playerId, String message) {
        onEntity(playerId, player -> player.sendMessage(staffModeNotice(StaffMessageStyle.style(Component.text(message)))));
    }

    private void safeMessage(UUID playerId, String message) {
        try {
            message(playerId, message);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Staff-mode player notification failed", exception);
        }
    }

    private void onRecoveryEntity(UUID playerId, Object attempt, Consumer<Player> operation) {
        onEntity(playerId, player -> {
            if (!recoveryGate.owns(playerId, attempt)) {
                return;
            }
            try {
                operation.accept(player);
            } catch (RuntimeException exception) {
                recoveryGate.retry(playerId, attempt);
                plugin.getLogger().log(Level.SEVERE, "Staff recovery entity operation failed", exception);
            }
        }, () -> recoveryGate.retry(playerId, attempt), exception -> {
            recoveryGate.retry(playerId, attempt);
            plugin.getLogger().log(Level.SEVERE, "Staff recovery entity operation could not be scheduled", exception);
        });
    }

    private void onEntity(UUID playerId, Consumer<Player> operation) {
        onEntity(playerId, operation, () -> {
        });
    }

    private void onEntity(UUID playerId, Consumer<Player> operation, Runnable retired) {
        onEntity(playerId, operation, retired, exception -> { throw exception; });
    }

    private void onEntity(UUID playerId, Consumer<Player> operation, Runnable retired,
                          Consumer<RuntimeException> schedulingFailure) {
        try {
            plugin.getServer().getGlobalRegionScheduler().execute(plugin, () -> {
                boolean scheduled = false;
                try {
                    Player player = plugin.getServer().getPlayer(playerId);
                    if (player != null) {
                        scheduled = player.getScheduler().execute(
                                plugin, () -> operation.accept(player), retired, 1L);
                    }
                } catch (RuntimeException exception) {
                    schedulingFailure.accept(exception);
                    return;
                }
                if (!scheduled) {
                    retired.run();
                }
            });
        } catch (RuntimeException exception) {
            schedulingFailure.accept(exception);
        }
    }
}
