package net.enthusia.staff.paper.command;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.enthusia.staff.common.CaseId;
import net.enthusia.staff.common.IdempotencyKey;
import net.enthusia.staff.domain.OperationalMode;
import net.enthusia.staff.domain.application.SanctionChangeService;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.casefile.SanctionReview;
import net.enthusia.staff.domain.ports.CaseReviewStore;
import net.enthusia.staff.domain.sanction.ExactSanctionChangeRequest;
import net.enthusia.staff.domain.sanction.ExactSanctionChangeResult;
import net.enthusia.staff.domain.sanction.SanctionActionLimits;
import net.enthusia.staff.domain.sanction.SanctionChangeAction;
import net.enthusia.staff.domain.sanction.SanctionStatus;
import net.enthusia.staff.paper.auth.PaperStaffRankResolver;
import net.kyori.adventure.text.Component;
import net.luckperms.api.LuckPermsProvider;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class ImportedBanRecoveryCommand implements CommandExecutor, Listener {
    private static final String PERMISSION = "enthusiastaff.sanction.recover-litebans";
    private static final long CONFIRMATION_SECONDS = 90;
    private final Dependencies dependencies;
    private final CommandResponseDispatcher responses;
    private final ConcurrentHashMap<UUID, Pending> pending = new ConcurrentHashMap<>();

    public ImportedBanRecoveryCommand(Dependencies dependencies) {
        this.dependencies = dependencies;
        this.responses = new CommandResponseDispatcher(dependencies.plugin());
    }

    public record Dependencies(
            JavaPlugin plugin, Clock clock, Predicate<UUID> onDuty, Function<UUID, UUID> sessionId,
            Supplier<OperationalMode> mode, Supplier<CaseReviewStore> reviews,
            Supplier<SanctionChangeService> changes, Supplier<SanctionActionLimits> limits,
            ExecutorService workers
    ) {
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player) || !authorized(player)) {
            send(sender, "Imported ban recovery requires a Founder in Staff Mode with recovery permission.");
            return true;
        }
        if (args.length == 2 && "confirm".equalsIgnoreCase(args[0])) {
            confirm(player, args[1]);
        } else if (args.length >= 3 && "preview".equalsIgnoreCase(args[0])) {
            preview(player, args);
        } else {
            send(sender, "Usage: /" + label + " preview <case-id> <reason> or /" + label + " confirm <code>");
        }
        return true;
    }

    private boolean authorized(Player player) {
        return canUse(player, dependencies.onDuty(), dependencies.mode().get());
    }

    static boolean canUse(CommandSender sender, Predicate<UUID> onDuty, OperationalMode mode) {
        return sender instanceof Player player && mode == OperationalMode.ACTIVE
                && player.hasPermission(PERMISSION)
                && PaperStaffRankResolver.resolveIdentity(player::hasPermission).orElse(null) == StaffRank.FOUNDER
                && onDuty.test(player.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }

    private void preview(Player player, String[] args) {
        CaseId id;
        try {
            id = new CaseId(args[1]);
        } catch (IllegalArgumentException exception) {
            send(player, "Use the exact case ID from moderation history.");
            return;
        }
        String reason = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length)).strip();
        if (!dependencies.limits().get().accepts(reason)) {
            send(player, "Enter an audit reason within the configured length limits.");
            return;
        }
        UUID founder = player.getUniqueId();
        UUID session = dependencies.sessionId().apply(founder);
        if (session == null) {
            send(player, "Staff Mode changed. Run the preview again.");
            return;
        }
        pending.remove(founder);
        submit(player, () -> {
            CaseReviewStore reviews = dependencies.reviews().get();
            var review = reviews == null ? null : reviews.find(id).orElse(null);
            if (review == null || !"litebans-import-v1".equals(review.configurationVersion())
                    || !"SYSTEM".equals(review.actorRank()) || !"legacy".equals(review.sanctionFamily())) {
                send(player, "No eligible imported ban was found for that case.");
                return;
            }
            List<SanctionReview> bans = review.sanctions().stream()
                    .filter(sanction -> sanction.type().isBan() && sanction.status() == SanctionStatus.ACTIVE
                            && sanction.expirationAt().map(end -> end.isAfter(dependencies.clock().instant()))
                                    .orElse(true))
                    .toList();
            if (bans.size() != 1) {
                send(player, "This case does not have exactly one active imported ban.");
                return;
            }
            SanctionReview ban = bans.getFirst();
            responses.execute(player, () -> {
                if (!authorized(player) || !session.equals(dependencies.sessionId().apply(founder))) {
                    return;
                }
                Instant now = dependencies.clock().instant();
                pending.values().removeIf(value -> !value.expiresAt().isAfter(now));
                String code = UUID.randomUUID().toString();
                pending.put(founder, new Pending(ban.sanctionId(), ban.revision(), reason,
                        code, now.plusSeconds(CONFIRMATION_SECONDS), session));
                send(player, "Review only: " + ban.type().name() + " in case " + id.value()
                        + ", sanction " + ban.sanctionId()
                        + ". Expiration: " + ban.expirationAt().map(Instant::toString).orElse("permanent")
                        + ". Ending a network ban can affect linked matches.");
                send(player, "Nothing has changed. Confirm within 90 seconds: /recoverimportedban confirm " + code);
            });
        });
    }

    private void confirm(Player player, String code) {
        UUID founder = player.getUniqueId();
        Pending approval = pending.get(founder);
        if (approval == null || !approval.code().equals(code)
                || !approval.expiresAt().isAfter(dependencies.clock().instant())
                || !approval.session().equals(dependencies.sessionId().apply(founder))
                || !pending.remove(founder, approval)) {
            send(player, "No matching unexpired preview. Run the preview again.");
            return;
        }
        Actor actor = new Actor(founder, player.getName(), StaffRank.FOUNDER);
        submit(player, () -> {
            SanctionChangeService changes = dependencies.changes().get();
            if (changes == null || !mayApplyQueued(dependencies.mode().get(),
                    dependencies.onDuty().test(founder), approval.session(),
                    dependencies.sessionId().apply(founder), dependencies.clock().instant(), approval.expiresAt(),
                    () -> livePermissions(founder))) {
                send(player, "Recovery authority, storage, or confirmation expired. Nothing was changed.");
                return;
            }
            var request = new ExactSanctionChangeRequest(
                    new IdempotencyKey("litebans-recovery:" + approval.code()), approval.sanctionId(),
                    approval.revision(), actor, SanctionChangeAction.END_EARLY, Optional.empty(), approval.reason(),
                    Optional.empty(), Optional.empty(), ExactSanctionChangeRequest.RECOVERY_ORIGIN, false, true);
            var result = changes.applyExact(request, dependencies.mode().get(), dependencies.limits().get());
            if (result instanceof ExactSanctionChangeResult.Applied applied) {
                send(player, "Imported ban ended and audited for case " + applied.caseId().value() + ".");
            } else if (result instanceof ExactSanctionChangeResult.Rejected rejected) {
                send(player, "No change: " + rejected.message());
            } else if (result instanceof ExactSanctionChangeResult.NoChange noChange) {
                send(player, "No change: " + noChange.message());
            }
        });
    }

    static boolean mayApplyQueued(OperationalMode mode, boolean onDuty, UUID approvedSession, UUID currentSession,
            Instant now, Instant expiresAt, Supplier<Predicate<String>> livePermissions) {
        if (mode != OperationalMode.ACTIVE || !onDuty || approvedSession == null
                || !approvedSession.equals(currentSession) || !now.isBefore(expiresAt)) {
            return false;
        }
        Predicate<String> permissions = livePermissions.get();
        return permissions != null && permissions.test(PERMISSION)
                && PaperStaffRankResolver.resolveIdentity(permissions).orElse(null) == StaffRank.FOUNDER;
    }

    // LuckPerms lookup stays off the player scheduler; do not read Bukkit attachments from a worker.
    private static Predicate<String> livePermissions(UUID founder) {
        try {
            var user = LuckPermsProvider.get().getUserManager().getUser(founder);
            if (user == null) {
                return null;
            }
            var permissions = user.getCachedData().getPermissionData();
            return permission -> permissions.checkPermission(permission).asBoolean();
        } catch (IllegalStateException | NoClassDefFoundError unavailable) {
            return null;
        }
    }

    private void submit(Player player, Runnable work) {
        try {
            dependencies.workers().execute(() -> {
                try {
                    work.run();
                } catch (RuntimeException exception) {
                    dependencies.plugin().getLogger().log(Level.WARNING, "Imported ban recovery failed", exception);
                    send(player, "The outcome could not be verified. Check case history before retrying.");
                }
            });
        } catch (RejectedExecutionException exception) {
            send(player, "The moderation queue is full. No change was submitted.");
        }
    }

    private void send(CommandSender sender, String message) {
        responses.send(sender, Component.text(message));
    }

    private record Pending(UUID sanctionId, long revision, String reason, String code, Instant expiresAt, UUID session) {
    }
}
