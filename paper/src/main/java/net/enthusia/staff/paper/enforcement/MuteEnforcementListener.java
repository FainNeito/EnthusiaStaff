package net.enthusia.staff.paper.enforcement;

import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.enthusia.staff.domain.OperationalMode;
import net.enthusia.staff.domain.player.PlayerPlatform;
import net.enthusia.staff.domain.ports.PlayerDirectory;
import net.enthusia.staff.domain.ports.AltMuteEvasionAlertStore;
import net.enthusia.staff.domain.ports.SanctionLookup;
import net.enthusia.staff.domain.sanction.ActiveSanction;
import net.enthusia.staff.domain.sanction.SanctionType;
import net.enthusia.staff.paper.PlayerMessageDispatcher;
import net.enthusia.staff.paper.client.PaperPlayerPlatformResolver;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class MuteEnforcementListener implements Listener, AutoCloseable {
    /**
     * Operator override for mute verification (M1): a sender holding this permission may chat
     * while their moderation status is still unverified, so a sanction-storage outage does not
     * silence the whole server.
     */
    public static final String VERIFICATION_OVERRIDE_PERMISSION = "enthusiastaff.override.mute-verification";

    private static final Duration CACHE_TTL = Duration.ofSeconds(45);
    private static final Set<SanctionType> MUTE_TYPES = Set.of(SanctionType.MUTE, SanctionType.PUBLIC_MUTE);
    private static final long NEXT_TICK = 1L;
    private static final Duration ATTEMPT_THROTTLE = Duration.ofMinutes(5);

    private final JavaPlugin plugin;
    private final Clock clock;
    private final String serverId;
    private final Supplier<OperationalMode> mode;
    private final Supplier<SanctionLookup> sanctions;
    private final Supplier<PlayerDirectory> players;
    private final ExecutorService workers;
    private final Supplier<AltMuteEvasionAlertStore> muteEvasionAlerts;
    private final ConcurrentHashMap<UUID, Instant> lastMuteEvasionAlert = new ConcurrentHashMap<>();
    private final PaperPlayerPlatformResolver platforms;
    private final PlayerMessageDispatcher messages;
    private final DiscordMuteVerifier discordMutes;
    private final MuteRefreshGate refreshes;
    private final ConcurrentHashMap<UUID, Entry> cache = new ConcurrentHashMap<>();
    private ScheduledTask refreshTask;
    private AutoCloseable voiceMute;

    public MuteEnforcementListener(
            JavaPlugin plugin,
            Clock clock,
            String serverId,
            Supplier<OperationalMode> mode,
            Supplier<SanctionLookup> sanctions,
            Supplier<PlayerDirectory> players,
            ExecutorService workers
    ) {
        this(plugin, clock, serverId, mode, sanctions, players, workers, () -> null);
    }

    public MuteEnforcementListener(
            JavaPlugin plugin,
            Clock clock,
            String serverId,
            Supplier<OperationalMode> mode,
            Supplier<SanctionLookup> sanctions,
            Supplier<PlayerDirectory> players,
            ExecutorService workers,
            Supplier<AltMuteEvasionAlertStore> muteEvasionAlerts
    ) {
        this.plugin = plugin;
        this.clock = clock;
        this.serverId = serverId;
        this.mode = mode;
        this.sanctions = sanctions;
        this.players = players;
        this.workers = workers;
        this.refreshes = new MuteRefreshGate(workers);
        this.muteEvasionAlerts = Objects.requireNonNull(muteEvasionAlerts, "muteEvasionAlerts");
        this.platforms = PaperPlayerPlatformResolver.discover(plugin);
        this.messages = new PlayerMessageDispatcher(plugin);
        this.discordMutes = new DiscordMuteVerifier(
                mode, sanctions, workers, clock, plugin.getLogger(), Duration.ofSeconds(2), 32);
    }

    public void start() {
        if (plugin.getServer().getPluginManager().isPluginEnabled("voicechat")) {
            try {
                voiceMute = VoiceMute.install(plugin, this::voiceStatus);
            } catch (RuntimeException | LinkageError failure) {
                plugin.getLogger().log(Level.WARNING, "Simple Voice Chat mute enforcement unavailable", failure);
            }
        }
        refreshTask = plugin.getServer().getAsyncScheduler().runAtFixedRate(
                plugin,
                ignored -> queueOnlineRefresh(),
                5,
                15,
                TimeUnit.SECONDS
        );
    }

    private void queueOnlineRefresh() {
        try {
            plugin.getServer().getGlobalRegionScheduler().execute(
                    plugin,
                    () -> scheduleRefreshes(
                            plugin,
                            List.copyOf(plugin.getServer().getOnlinePlayers()),
                            this::refresh
                    )
            );
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.FINE, "Mute refresh dispatch was skipped", exception);
        }
    }

    static void scheduleRefreshes(
            Plugin plugin,
            Iterable<? extends Player> onlinePlayers,
            Consumer<UUID> refresh
    ) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(onlinePlayers, "onlinePlayers");
        Objects.requireNonNull(refresh, "refresh");
        for (Player player : onlinePlayers) {
            try {
                boolean scheduled = player.getScheduler().execute(
                        plugin,
                        () -> refresh.accept(player.getUniqueId()),
                        () -> { },
                        NEXT_TICK
                );
                if (!scheduled) {
                    plugin.getLogger().fine("Mute refresh player is no longer schedulable");
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.FINE, "Mute refresh player dispatch was skipped", exception);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        String username = player.getName();
        PlayerPlatform platform = platforms.resolve(playerId);
        Instant seenAt = clock.instant();
        submit(() -> {
            PlayerDirectory directory = players.get();
            if (directory != null) {
                directory.recordSeenVerified(playerId, username, platform, serverId, seenAt);
            }
            refreshNow(playerId);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        cache.remove(event.getPlayer().getUniqueId());
        lastMuteEvasionAlert.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPaperChat(AsyncChatEvent event) {
        enforce(event.getPlayer(), event::setCancelled);
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onLegacyChat(AsyncPlayerChatEvent event) {
        enforce(event.getPlayer(), event::setCancelled);
    }

    private void enforce(Player player, java.util.function.Consumer<Boolean> cancellation) {
        if (mode.get() != OperationalMode.ACTIVE) {
            return;
        }
        Entry entry = cache.get(player.getUniqueId());
        if (entry == null || entry.validUntil().isBefore(clock.instant())) {
            if (player.hasPermission(VERIFICATION_OVERRIDE_PERMISSION)) {
                // Explicit operator override applies only while verification is unavailable,
                // not when an authoritative MUTE or PUBLIC_MUTE has been confirmed.
                refresh(player);
                return;
            }
            cancellation.accept(true);
            notifyPlayer(player, "Your moderation status is still being verified. Please try again shortly.");
            refresh(player);
            return;
        }
        if (!entry.active().isEmpty()) {
            cancellation.accept(true);
            ActiveSanction mute = preferredMute(entry.active());
            recordInheritedMuteAttempt(player.getUniqueId(), mute);
            String prefix = mute.type() == SanctionType.PUBLIC_MUTE
                    ? "You are muted from public chat"
                    : "You are muted";
            String detail = mute.expiresAt()
                    .map(end -> "Time left: " + MuteTimeFormat.remaining(clock.instant(), end)
                            + " (ends " + MuteTimeFormat.endTime(end) + ")")
                    .orElse("This mute is permanent");
            notifyPlayer(player, prefix + " (case " + mute.caseId() + "). " + detail + ".");
        } else {
            recordSuspectedChat(player.getUniqueId());
        }
    }

    private void recordSuspectedChat(UUID playerId) {
        Instant now = clock.instant();
        Instant last = lastMuteEvasionAlert.putIfAbsent(playerId, now);
        if (last != null && (last.plus(ATTEMPT_THROTTLE).isAfter(now)
                || !lastMuteEvasionAlert.replace(playerId, last, now))) {
            return;
        }
        submit(() -> {
            try {
                AltMuteEvasionAlertStore alerts = muteEvasionAlerts.get();
                if (alerts != null) {
                    alerts.recordSuspectedChat(playerId, serverId, now);
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.WARNING, "Suspected-alt chat review lookup failed", exception);
            }
        });
    }

    private void recordInheritedMuteAttempt(UUID playerId, ActiveSanction mute) {
        if (mute.inheritedFrom().isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        Instant prior = lastMuteEvasionAlert.putIfAbsent(playerId, now);
        if (prior != null) {
            if (prior.plus(ATTEMPT_THROTTLE).isAfter(now)
                    || !lastMuteEvasionAlert.replace(playerId, prior, now)) {
                return;
            }
        }
        submit(() -> {
            try {
                AltMuteEvasionAlertStore alerts = muteEvasionAlerts.get();
                if (alerts != null) {
                    alerts.recordBlockedChat(playerId, mute, serverId, now);
                }
            } catch (RuntimeException exception) {
                plugin.getLogger().log(Level.WARNING,
                        "Unable to record blocked chat by an inherited-muted account", exception);
            }
        });
    }

    private static ActiveSanction preferredMute(List<ActiveSanction> active) {
        return active.stream()
                .filter(sanction -> sanction.type() == SanctionType.MUTE)
                .findFirst()
                .orElseGet(active::getFirst);
    }

    private void refresh(Player player) {
        refresh(player.getUniqueId());
    }

    public void invalidate(UUID playerId) {
        cache.remove(playerId);
        refresh(playerId);
    }

    private CachedMuteStatus voiceStatus(UUID playerId) {
        Entry entry = cache.get(playerId);
        Instant now = clock.instant();
        if (mode.get() == OperationalMode.SHADOW_MIGRATION) {
            return CachedMuteStatus.CLEAR;
        }
        if (entry == null || !entry.validUntil().isAfter(now)) {
            return CachedMuteStatus.UNVERIFIED;
        }
        return voiceStatus(entry.active(), now);
    }

    static CachedMuteStatus voiceStatus(List<ActiveSanction> sanctions, Instant now) {
        CachedMuteStatus status = CachedMuteStatus.CLEAR;
        for (ActiveSanction mute : sanctions) {
            if (mute.expiresAt().isPresent() && !mute.expiresAt().get().isAfter(now)) {
                continue;
            }
            if (mute.type() == SanctionType.MUTE) {
                return CachedMuteStatus.MUTED;
            }
            if (mute.type() == SanctionType.PUBLIC_MUTE) {
                status = CachedMuteStatus.PUBLIC_MUTED;
            }
        }
        return status;
    }

    public CachedMuteStatus cachedStatus(UUID playerId) {
        if (playerId == null) {
            throw new IllegalArgumentException("playerId must be present");
        }
        if (mode.get() != OperationalMode.ACTIVE) {
            return CachedMuteStatus.CLEAR;
        }
        Entry entry = cache.get(playerId);
        if (entry == null || !entry.validUntil().isAfter(clock.instant())) {
            return CachedMuteStatus.UNVERIFIED;
        }
        if (entry.active().isEmpty()) {
            return CachedMuteStatus.CLEAR;
        }
        return entry.active().stream().anyMatch(sanction -> sanction.type() == SanctionType.MUTE)
                ? CachedMuteStatus.MUTED
                : CachedMuteStatus.PUBLIC_MUTED;
    }

    public CompletionStage<CachedMuteStatus> verifyDiscordStatus(UUID playerId) {
        return discordMutes.verify(playerId);
    }

    private void refresh(UUID playerId) {
        try {
            refreshes.enqueue(() -> refreshNow(playerId));
        } catch (RejectedExecutionException exception) {
            plugin.getLogger().warning("Mute refresh skipped because the bounded work queue is full");
        }
    }

    private void refreshNow(UUID playerId) {
        // onJoin writes the verified directory record outside this read-only gate.
        try {
            refreshes.read(() -> {
                SanctionLookup lookup = sanctions.get();
                if (lookup == null) {
                    return null;
                }
                Instant now = clock.instant();
                return new Entry(lookup.activeFor(playerId, MUTE_TYPES, now), now.plus(CACHE_TTL));
            }, entry -> {
                if (entry == null) {
                    cache.remove(playerId);
                } else {
                    cache.put(playerId, entry);
                }
            });
        } catch (RuntimeException exception) {
            cache.remove(playerId);
            plugin.getLogger().log(Level.SEVERE, "Authoritative mute lookup failed; chat remains fail-closed", exception);
        }
    }

    private void submit(Runnable action) {
        try {
            workers.execute(action);
        } catch (RejectedExecutionException exception) {
            plugin.getLogger().warning("Mute refresh skipped because the bounded work queue is full");
        }
    }

    private void notifyPlayer(Player player, String message) {
        messages.send(player, StaffMessageStyle.style(Component.text(message)));
    }

    @Override
    public void close() {
        if (voiceMute != null) {
            try {
                voiceMute.close();
            } catch (Exception failure) {
                plugin.getLogger().log(Level.WARNING, "Voice mute cleanup failed", failure);
            }
        }
        refreshes.close();
        discordMutes.close();
        if (refreshTask != null) {
            refreshTask.cancel();
        }
        cache.clear();
        lastMuteEvasionAlert.clear();
    }

    private record Entry(List<ActiveSanction> active, Instant validUntil) {
        private Entry {
            active = List.copyOf(active);
        }
    }

    public enum CachedMuteStatus {
        CLEAR,
        PUBLIC_MUTED,
        MUTED,
        UNVERIFIED
    }
}
