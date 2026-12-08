package net.enthusia.staff.paper.enforcement;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.enthusia.staff.domain.application.PunishmentPlan;
import net.enthusia.staff.domain.application.PunishmentService;
import net.enthusia.staff.domain.sanction.SanctionSpec;
import net.enthusia.staff.domain.sanction.SanctionType;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Applies online-only effects after the punishment transaction is durable. */
public final class PaperPunishmentCommitEffects implements AutoCloseable {
    private static final long OBSERVER_RETRY_SECONDS = 1L;

    private final JavaPlugin plugin;
    private final Supplier<PunishmentService> punishments;
    private final Supplier<MuteEnforcementListener> muteEnforcement;
    private volatile Optional<PunishmentService> observedService = Optional.empty();
    private volatile Runnable observerRemoval = () -> {
    };
    private volatile ScheduledTask observerTask;
    private volatile boolean closed;
    private final DeliveryClaims delivered = new DeliveryClaims();

    public PaperPunishmentCommitEffects(
            JavaPlugin plugin,
            Supplier<PunishmentService> punishments,
            Supplier<MuteEnforcementListener> muteEnforcement
    ) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.punishments = Objects.requireNonNull(punishments, "punishments");
        this.muteEnforcement = Objects.requireNonNull(muteEnforcement, "muteEnforcement");
    }

    public void start() {
        if (closed || observerTask != null) {
            return;
        }
        ensureObserverInstalled();
        observerTask = plugin.getServer().getAsyncScheduler().runAtFixedRate(
                plugin,
                ignored -> ensureObserverInstalled(),
                1L,
                OBSERVER_RETRY_SECONDS,
                TimeUnit.SECONDS
        );
    }

    void onPunishmentCommitted(PunishmentPlan plan) {
        if (plan == null || closed) {
            return;
        }
        invalidateMuteIfNeeded(plan.targetId(), plan.sanctions());
        CommitEffect effect = effectFor(plan.sanctions());
        if (effect == CommitEffect.NONE) {
            return;
        }
        Optional<java.time.Instant> muteExpiresAt = plan.sanctions().stream()
                .filter(spec -> spec.type() == SanctionType.MUTE || spec.type() == SanctionType.PUBLIC_MUTE)
                .findFirst()
                .flatMap(spec -> spec.length().expirationFrom(plan.issuedAt()));
        boolean mutePermanent = plan.sanctions().stream()
                .anyMatch(spec -> (spec.type() == SanctionType.MUTE || spec.type() == SanctionType.PUBLIC_MUTE)
                        && spec.length().isPermanent());
        dispatchToPlayer(plan.targetId(), player -> applyOnlineEffect(
                player, plan.caseId(), plan.publicReason(), effect,
                muteExpiresAt, mutePermanent, plan.issuedAt()));
    }

    public void onNetworkPunishmentCommitted(net.enthusia.staff.domain.network.PunishmentCommitNotification notification) {
        if (closed || !recent(notification.issuedAt(), java.time.Instant.now())) return;
        CommitEffect effect = effectForTypes(notification.types());
        if (effect == CommitEffect.NONE) return;
        if (effect == CommitEffect.BAN) {
            // A ban removed while its outbox was pending must not kick the player later.
            PunishmentService current = punishments.get();
            if (current == null) throw new IllegalStateException("punishment service unavailable");
            java.util.Set<SanctionType> bans = notification.types().stream().filter(SanctionType::isBan)
                    .collect(java.util.stream.Collectors.toSet());
            if (current.activeSanctions(notification.targetId(), bans, java.time.Instant.now()).stream()
                    .noneMatch(sanction -> sanction.caseId().equals(notification.caseId()))) return;
        }
        dispatchToPlayer(notification.targetId(), player -> applyOnlineEffect(player,
                notification.caseId(), notification.publicReason(), effect,
                Optional.empty(), false, notification.issuedAt()));
    }

    static boolean recent(java.time.Instant issuedAt, java.time.Instant now) {
        return !issuedAt.isAfter(now.plusSeconds(30)) && !issuedAt.isBefore(now.minusSeconds(120));
    }

    static CommitEffect effectFor(List<SanctionSpec> sanctions) {
        return effectForTypes(sanctions.stream().map(SanctionSpec::type).toList());
    }

    private static CommitEffect effectForTypes(List<SanctionType> types) {
        if (types.stream().anyMatch(SanctionType::isBan)) {
            return CommitEffect.BAN;
        }
        if (types.contains(SanctionType.KICK)) {
            return CommitEffect.KICK;
        }
        if (types.contains(SanctionType.WARNING)) {
            return CommitEffect.WARNING;
        }
        if (types.contains(SanctionType.MUTE) || types.contains(SanctionType.PUBLIC_MUTE)) {
            return CommitEffect.MUTE;
        }
        return CommitEffect.NONE;
    }

    private void invalidateMuteIfNeeded(UUID playerId, List<SanctionSpec> sanctions) {
        if (sanctions.stream().noneMatch(spec ->
                spec.type() == SanctionType.MUTE || spec.type() == SanctionType.PUBLIC_MUTE)) {
            return;
        }
        MuteEnforcementListener enforcement = muteEnforcement.get();
        if (enforcement != null) {
            enforcement.invalidate(playerId);
        }
    }

    private void applyOnlineEffect(
            Player player,
            net.enthusia.staff.common.CaseId caseId,
            String reason,
            CommitEffect effect,
            Optional<java.time.Instant> muteExpiresAt,
            boolean mutePermanent,
            java.time.Instant issuedAt
    ) {
        if (!delivered.claim(caseId, player.getUniqueId(), java.time.Instant.now())) return;
        switch (effect) {
            case BAN -> player.kick(Component.text(
                    "You are banned. " + reason + " (case " + caseId + ')'
            ));
            case KICK -> player.kick(Component.text(
                    "You were kicked. " + reason + " (case " + caseId + ')'
            ));
            case WARNING -> StaffWarningPresentation.show(player, reason, caseId);
            case MUTE -> StaffMutePresentation.show(player, reason, caseId, muteExpiresAt, mutePermanent, issuedAt);
            case NONE -> {
            }
            default -> throw new IllegalStateException("Unhandled punishment commit effect");
        }
    }

    static final class DeliveryClaims {
        private final java.util.Map<DeliveryKey, java.time.Instant> cases = new java.util.HashMap<>();
        private record DeliveryKey(net.enthusia.staff.common.CaseId caseId, UUID playerId) { }
        private final Object lock = new Object();

        boolean claim(net.enthusia.staff.common.CaseId caseId, UUID playerId, java.time.Instant now) {
            if (caseId == null || playerId == null || now == null) {
                throw new IllegalArgumentException("online punishment claim fields must be present");
            }
            DeliveryKey key = new DeliveryKey(caseId, playerId);
            synchronized (lock) {
                cases.entrySet().removeIf(entry -> entry.getValue().isBefore(now.minusSeconds(300)));
                if (cases.containsKey(key) || cases.size() >= 10_000) return false;
                cases.put(key, now);
                return true;
            }
        }
    }

    private void ensureObserverInstalled() {
        if (closed) {
            return;
        }
        try {
            PunishmentService current = punishments.get();
            if (current == null || observedService.filter(service -> service == current).isPresent()) {
                return;
            }
            observerRemoval.run();
            observerRemoval = current.addCommittedObserver(this::onPunishmentCommitted);
            observedService = Optional.of(current);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.FINE, "Punishment commit effects are not ready yet", exception);
        }
    }

    private void dispatchToPlayer(UUID playerId, java.util.function.Consumer<Player> action) {
        try {
            routeToPlayer(
                    playerId,
                    callback -> plugin.getServer().getGlobalRegionScheduler().execute(plugin, callback),
                    plugin.getServer()::getPlayer,
                    (player, callback) -> player.getScheduler().execute(plugin, callback, null, 1L),
                    player -> !closed && player.isOnline(),
                    action,
                    failure -> plugin.getLogger().log(Level.WARNING,
                            "Online punishment effect could not be delivered safely to " + playerId,
                            failure)
            );
        } catch (RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Online punishment effect could not be queued for " + playerId, failure);
        }
    }

    /**
     * Testable production routing boundary: lookup runs after global dispatch,
     * while player identity, eligibility and effects run on the entity owner.
     */
    static void routeToPlayer(
            UUID playerId,
            java.util.function.Consumer<Runnable> globalDispatcher,
            java.util.function.Function<UUID, Player> lookup,
            PunishmentCommitOwnerDispatch.OwnerScheduler ownerScheduler,
            java.util.function.Predicate<Player> eligible,
            java.util.function.Consumer<Player> action,
            java.util.function.Consumer<RuntimeException> onFailure
    ) {
        globalDispatcher.accept(() ->
                PunishmentCommitOwnerDispatch.forward(
                        playerId, lookup, ownerScheduler, eligible, action, onFailure));
    }

    @Override
    public void close() {
        closed = true;
        ScheduledTask task = observerTask;
        if (task != null) {
            task.cancel();
        }
        observedService = Optional.empty();
        Runnable removal = observerRemoval;
        observerRemoval = () -> {
        };
        removal.run();
    }

    enum CommitEffect {
        NONE,
        WARNING,
        MUTE,
        KICK,
        BAN
    }
}
