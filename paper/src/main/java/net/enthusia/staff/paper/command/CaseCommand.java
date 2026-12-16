package net.enthusia.staff.paper.command;

import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import java.util.function.Function;
import java.util.logging.Level;
import net.enthusia.staff.common.CaseId;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.auth.ModerationAction;
import net.enthusia.staff.domain.casefile.CaseReview;
import net.enthusia.staff.domain.casefile.SanctionReview;
import net.enthusia.staff.domain.history.CaseHistoryDetail;
import net.enthusia.staff.domain.history.HistoryQueryOptions;
import net.enthusia.staff.domain.history.ModerationHistoryEntry;
import net.enthusia.staff.domain.player.PlayerNames;
import net.enthusia.staff.domain.ports.CaseLookup;
import net.enthusia.staff.domain.ports.PlayerDirectory;
import net.enthusia.staff.domain.ports.ModerationHistoryStore;
import net.enthusia.staff.domain.sanction.SanctionLength;
import net.enthusia.staff.domain.sanction.SanctionSpec;
import net.enthusia.staff.paper.auth.PaperActorResolver;
import net.enthusia.staff.paper.config.ModerationFeatureSettings;
import net.enthusia.staff.paper.inventory.ConfiscationCoordinator;
import net.kyori.adventure.text.Component;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class CaseCommand implements CommandExecutor {
    private static final String RESTORE_PERMISSION = "enthusiastaff.case.restoreitems";
    private static final String ENTRY_SEPARATOR = " | ";
    private static final int CASE_SUBCOMMAND_ARGUMENT_COUNT = 2;
    private static final int DIRECT_CASE_ARGUMENT_COUNT = 1;

    private final JavaPlugin plugin;
    private final Supplier<CaseLookup> cases;
    private final Supplier<PlayerDirectory> players;
    private final Supplier<ConfiscationCoordinator> confiscation;
    private final Supplier<ModerationHistoryStore> histories;
    private final Supplier<ModerationFeatureSettings> settings;
    private final AuthorizationPolicy authorization;
    private final ExecutorService workers;
    private final CommandResponseDispatcher responses;

    public CaseCommand(
            JavaPlugin plugin,
            Supplier<CaseLookup> cases,
            Supplier<ConfiscationCoordinator> confiscation,
            AuthorizationPolicy authorization,
            ExecutorService workers
    ) {
        this(plugin, cases, confiscation, null, null, () -> null, authorization, workers);
    }

    public CaseCommand(
            JavaPlugin plugin,
            Supplier<CaseLookup> cases,
            Supplier<ConfiscationCoordinator> confiscation,
            Supplier<ModerationHistoryStore> histories,
            Supplier<ModerationFeatureSettings> settings,
            Supplier<PlayerDirectory> players,
            AuthorizationPolicy authorization,
            ExecutorService workers
    ) {
        this.plugin = java.util.Objects.requireNonNull(plugin, "plugin");
        this.cases = java.util.Objects.requireNonNull(cases, "cases");
        this.confiscation = java.util.Objects.requireNonNull(confiscation, "confiscation");
        this.histories = histories;
        this.settings = settings;
        this.players = java.util.Objects.requireNonNull(players, "players");
        this.authorization = java.util.Objects.requireNonNull(authorization, "authorization");
        this.workers = java.util.Objects.requireNonNull(workers, "workers");
        this.responses = new CommandResponseDispatcher(plugin);
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] arguments
    ) {
        if (arguments.length > 0 && arguments[0].equalsIgnoreCase("restoreitems")) {
            return restore(sender, label, arguments);
        }
        return detail(sender, label, arguments);
    }

    private boolean detail(CommandSender sender, String label, String[] arguments) {
        if (!EstaffCommand.requirePermission(
                sender,
                HistoryCommand.VIEW_PERMISSION,
                "You do not have permission to view case history."
        )) {
            return true;
        }
        String rawCaseId;
        if (arguments.length == DIRECT_CASE_ARGUMENT_COUNT) {
            rawCaseId = arguments[0];
        } else if (arguments.length == CASE_SUBCOMMAND_ARGUMENT_COUNT && arguments[0].equalsIgnoreCase("view")) {
            rawCaseId = arguments[1];
        } else {
            sender.sendMessage(StaffMessageStyle.style(Component.text("Usage: /" + label + " [view] <case-id>")));
            return true;
        }
        CaseId caseId;
        try {
            caseId = new CaseId(rawCaseId);
        } catch (IllegalArgumentException exception) {
            sender.sendMessage(StaffMessageStyle.style(Component.text("Invalid case ID: " + sanitized(exception.getMessage()))));
            return true;
        }
        boolean sensitive = sender instanceof ConsoleCommandSender
                || sender.hasPermission(HistoryCommand.SENSITIVE_PERMISSION);
        submit(sender, () -> loadDetail(sender, caseId, sensitive));
        return true;
    }

    private void loadDetail(CommandSender sender, CaseId caseId, boolean sensitive) {
        if (histories == null || settings == null) {
            responses.send(sender, Component.text("Case history is unavailable in this runtime."));
            return;
        }
        ModerationHistoryStore store = histories.get();
        if (store == null) {
            responses.send(sender, Component.text("Case history is unavailable while storage is offline."));
            return;
        }
        ModerationFeatureSettings active = settings.get();
        if (active == null) {
            responses.send(sender, Component.text(
                    "Case history is unavailable because validated settings are not active."
            ));
            return;
        }
        try {
            Optional<CaseHistoryDetail> loaded = store.caseDetail(
                    caseId,
                    new HistoryQueryOptions(
                            active.includeRequestEvents(),
                            active.includeAppealEvents(),
                            sensitive
                    )
            );
            if (loaded.isEmpty()) {
                responses.send(sender, Component.text("That case does not exist."));
                return;
            }
            responses.send(sender, render(loaded.orElseThrow(), active, sensitive, casePlayerNames()));
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.WARNING, "Sanitized case history query failed for " + caseId, exception);
            responses.send(sender, Component.text("Case history could not be loaded; see the server log."));
        }
    }

    private Function<UUID, String> casePlayerNames() {
        PlayerNames names = new PlayerNames(players.get());
        return playerId -> {
            try {
                return names.apply(playerId);
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.FINE, "Case player name lookup failed", failure);
                return PlayerNames.UNKNOWN_PLAYER;
            }
        };
    }

    private static List<Component> render(
            CaseHistoryDetail detail,
            ModerationFeatureSettings settings,
            boolean sensitive,
            Function<UUID, String> names
    ) {
        CaseReview review = detail.caseReview();
        DateTimeFormatter formatter = ModerationTimestampFormatter.inZone(settings.historyTimezone());
        List<Component> lines = new ArrayList<>();
        appendHeader(lines, review, formatter, names);
        appendPolicy(lines, review);
        appendSensitive(lines, review, sensitive, names);
        appendSanctions(lines, detail, review, formatter);
        appendTimeline(lines, detail.timeline(), formatter, sensitive, names);
        return List.copyOf(lines);
    }

    private static void appendHeader(
            List<Component> lines,
            CaseReview review,
            DateTimeFormatter formatter,
            Function<UUID, String> names
    ) {
        lines.add(Component.text(
                "Case " + review.caseId().value() + " | subject "
                        + review.minecraftTargetId().map(names).orElse("Discord-only moderation subject")
                        + ENTRY_SEPARATOR + human(review.sanctionFamily())
                        + ENTRY_SEPARATOR + human(review.state().name())
        ));
        lines.add(Component.text(
                "Created " + formatter.format(review.issuedAt()) + " | public reason: " + review.publicReason()
        ));
    }

    private static void appendPolicy(List<Component> lines, CaseReview review) {
        review.punishmentStep().ifPresent(step -> lines.add(Component.text(
                "Policy snapshot: version " + review.configurationVersion()
                        + " | raw/effective ordinal " + step.rawOrdinal() + "/" + step.effectiveOrdinal()
                        + " | selected ordinal " + step.selectedOrdinal().map(Object::toString).orElse("unavailable")
                        + " | step " + step.label()
                        + " | recommendation " + step.recommendedSanctions()
                                .map(CaseCommand::recommendation)
                                .orElse("unavailable for this legacy case")
        )));
    }

    private static void appendSensitive(List<Component> lines, CaseReview review, boolean sensitive,
                                        Function<UUID, String> names) {
        if (!sensitive) {
            return;
        }
        lines.add(Component.text(
                "Actor: " + actorName(Optional.of(review.actorName()), Optional.of(review.actorId()), names)
                        + " (" + review.actorRank() + ")"
        ));
        if (!review.internalExplanation().isBlank()) {
            lines.add(Component.text("Internal explanation: " + review.internalExplanation()));
        }
    }

    private static void appendSanctions(
            List<Component> lines,
            CaseHistoryDetail detail,
            CaseReview review,
            DateTimeFormatter formatter
    ) {
        if (review.sanctions().isEmpty()) {
            lines.add(Component.text("No sanctions are attached to this case."));
            return;
        }
        lines.add(Component.text("Sanctions:"));
        for (SanctionReview sanction : review.sanctions()) {
            lines.add(Component.text(
                    "- " + sanction.sanctionId() + ENTRY_SEPARATOR + human(sanction.type().name())
                            + ENTRY_SEPARATOR + human(effectiveStatus(sanction).name())
                            + " | issued " + formatter.format(sanction.issuedAt())
                            + " | original expiration "
                            + expiration(originalExpiration(detail.timeline(), sanction), formatter)
                            + " | current expiration " + expiration(sanction.expirationAt(), formatter)
                            + sanction.endedAt().map(value -> " | ended " + formatter.format(value)).orElse("")
            ));
        }
    }

    private static void appendTimeline(
            List<Component> lines,
            List<ModerationHistoryEntry> timeline,
            DateTimeFormatter formatter,
            boolean sensitive,
            Function<UUID, String> names
    ) {
        lines.add(Component.text("Timeline:"));
        for (ModerationHistoryEntry entry : timeline) {
            lines.add(Component.text(formatTimelineEntry(entry, formatter, sensitive, names)));
        }
    }

    private static String formatTimelineEntry(
            ModerationHistoryEntry entry,
            DateTimeFormatter formatter,
            boolean sensitive,
            Function<UUID, String> names
    ) {
        StringBuilder line = new StringBuilder(128)
                .append("- ")
                .append(formatter.format(entry.occurredAt()))
                .append(ENTRY_SEPARATOR)
                .append(human(entry.eventType().name()))
                .append(ENTRY_SEPARATOR)
                .append(human(entry.status()));
        entry.sanctionId().ifPresent(value -> line.append(" | sanction ").append(value));
        entry.punishmentRequestId().ifPresent(value -> line.append(" | request ").append(value));
        entry.appealId().ifPresent(value -> line.append(" | appeal ").append(value));
        if (!entry.originalExpiration().equals(entry.resultingExpiration())) {
            line.append(" | expiration ")
                    .append(expiration(entry.originalExpiration(), formatter))
                    .append(" -> ")
                    .append(expiration(entry.resultingExpiration(), formatter));
        }
        if (!entry.publicReason().isBlank()) {
            line.append(" | reason: ").append(entry.publicReason());
        }
        if (sensitive) {
            if (entry.actorName().isPresent() || entry.actorId().isPresent()) {
                line.append(" | actor: ").append(actorName(entry.actorName(), entry.actorId(), names));
            }
            entry.sensitiveReason().ifPresent(value -> line.append(" | internal: ").append(value));
        }
        return line.toString();
    }

    private static String actorName(Optional<String> recordedName, Optional<UUID> id, Function<UUID, String> names) {
        return recordedName.map(PlayerNames::display).filter(name -> !PlayerNames.UNKNOWN_PLAYER.equals(name))
                .orElseGet(() -> id.map(names).orElse(PlayerNames.UNKNOWN_PLAYER));
    }

    private static String recommendation(List<SanctionSpec> sanctions) {
        return sanctions.stream()
                .map(CaseCommand::recommendationPart)
                .collect(java.util.stream.Collectors.joining(", "));
    }

    private static String recommendationPart(SanctionSpec sanction) {
        return human(sanction.type().name()) + " (" + sanctionLength(sanction.length()) + ")";
    }

    private static String sanctionLength(SanctionLength length) {
        return switch (length.kind()) {
            case INSTANT -> "instant";
            case PERMANENT -> "permanent";
            case TEMPORARY -> humanDuration(length.temporary().orElseThrow());
        };
    }

    static String humanDuration(Duration duration) {
        if (duration == null || duration.isNegative()) {
            throw new IllegalArgumentException("duration must be non-negative");
        }
        List<String> parts = new ArrayList<>();
        appendDurationPart(parts, duration.toDaysPart(), "day");
        appendDurationPart(parts, duration.toHoursPart(), "hour");
        appendDurationPart(parts, duration.toMinutesPart(), "minute");
        appendDurationPart(parts, duration.toSecondsPart(), "second");
        return parts.isEmpty() ? "0 seconds" : String.join(" ", parts);
    }

    private static void appendDurationPart(List<String> parts, long value, String unit) {
        if (value > 0) {
            parts.add(value + " " + unit + (value == 1 ? "" : "s"));
        }
    }

    private static Optional<java.time.Instant> originalExpiration(
            List<ModerationHistoryEntry> timeline,
            SanctionReview sanction
    ) {
        return timeline.stream()
                .filter(entry -> entry.eventType() == net.enthusia.staff.domain.history.HistoryEventType.SANCTION_CREATED)
                .filter(entry -> entry.sanctionId().filter(sanction.sanctionId()::equals).isPresent())
                .map(ModerationHistoryEntry::originalExpiration)
                .findFirst()
                .orElse(sanction.expirationAt());
    }

    private static String expiration(
            Optional<java.time.Instant> value,
            DateTimeFormatter formatter
    ) {
        return value.map(formatter::format).orElse("permanent/no expiration");
    }

    private static net.enthusia.staff.domain.sanction.SanctionStatus effectiveStatus(SanctionReview sanction) {
        if (sanction.active() && sanction.expirationAt().isPresent()
                && !sanction.expirationAt().orElseThrow().isAfter(java.time.Instant.now())) {
            return net.enthusia.staff.domain.sanction.SanctionStatus.EXPIRED;
        }
        return sanction.status();
    }

    private boolean restore(CommandSender sender, String label, String[] arguments) {
        if (!CommandPermissionGate.require(
                sender,
                RESTORE_PERMISSION,
                "You do not have permission to restore confiscated assets."
        )) {
            return true;
        }
        if (!(sender instanceof Player viewer)) {
            sender.sendMessage(StaffMessageStyle.style("Confiscated-item restoration requires an in-game staff actor."));
            return true;
        }
        Actor actor = PaperActorResolver.resolve(viewer).orElse(null);
        if (actor == null || !authorization.permits(actor, ModerationAction.RESTORE_ASSETS)) {
            viewer.sendMessage(StaffMessageStyle.style(Component.text("Only the Founder may restore confiscated assets.")));
            return true;
        }
        if (arguments.length != 2) {
            viewer.sendMessage(StaffMessageStyle.style(Component.text("Usage: /" + label + " restoreitems <case-id>")));
            return true;
        }
        CaseId caseId;
        try {
            caseId = new CaseId(arguments[1]);
        } catch (IllegalArgumentException exception) {
            viewer.sendMessage(StaffMessageStyle.style(Component.text("Invalid case ID: " + sanitized(exception.getMessage()))));
            return true;
        }
        submit(viewer, () -> resolveAndRestore(viewer, caseId));
        return true;
    }

    private void resolveAndRestore(Player viewer, CaseId caseId) {
        CaseLookup loadedCases = cases.get();
        ConfiscationCoordinator coordinator = confiscation.get();
        if (loadedCases == null) {
            message(viewer, "Case storage is not ready; nothing changed.");
            return;
        }
        if (coordinator == null) {
            message(viewer, "Confiscated-item restoration integration is unavailable.");
            return;
        }
        try {
            UUID targetId = loadedCases.target(caseId).orElse(null);
            if (targetId == null) {
                message(viewer, "That case does not exist.");
                return;
            }
            viewer.getScheduler().execute(plugin, () -> {
                Player target = plugin.getServer().getPlayer(targetId);
                if (target == null) {
                    viewer.sendMessage(StaffMessageStyle.style(Component.text(
                            "Confiscated-item restoration requires the case target on this backend."
                    )));
                    return;
                }
                coordinator.restore(viewer, target, caseId);
            }, null, 1L);
        } catch (RuntimeException exception) {
            plugin.getLogger().log(Level.SEVERE, "Case restoration lookup failed", exception);
            message(viewer, "Case restoration lookup failed; nothing changed.");
        }
    }

    private void submit(CommandSender sender, Runnable task) {
        try {
            workers.execute(task);
        } catch (RejectedExecutionException exception) {
            sender.sendMessage(StaffMessageStyle.style(Component.text("The moderation work queue is full; nothing changed.")));
        }
    }

    private void message(Player viewer, String body) {
        viewer.getScheduler().execute(
                plugin,
                () -> viewer.sendMessage(StaffMessageStyle.style(Component.text(body))),
                null,
                1L
        );
    }

    private static String human(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('_', ' ');
        return normalized.isEmpty()
                ? "Unknown"
                : Character.toUpperCase(normalized.charAt(0)) + normalized.substring(1);
    }

    private static String sanitized(String message) {
        return message == null || message.isBlank()
                ? "invalid value"
                : message.lines().findFirst().orElse("invalid value");
    }
}
