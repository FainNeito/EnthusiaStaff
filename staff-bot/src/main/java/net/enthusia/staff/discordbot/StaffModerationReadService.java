package net.enthusia.staff.discordbot;

import net.enthusia.staff.domain.player.PlayerNames;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.enthusia.staff.common.CaseId;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.casefile.CaseReview;
import net.enthusia.staff.domain.history.HistoryQueryOptions;
import net.enthusia.staff.domain.history.ModerationHistoryEntry;
import net.enthusia.staff.domain.history.ModerationHistoryPage;
import net.enthusia.staff.domain.investigation.InvestigationNote;
import net.enthusia.staff.domain.moderation.DiscordUserId;
import net.enthusia.staff.domain.moderation.ModerationSubjectId;
import net.enthusia.staff.domain.moderation.ModerationSubject;
import net.enthusia.staff.domain.player.PlayerIdentity;
import net.enthusia.staff.domain.player.PlayerPlatform;
import net.enthusia.staff.domain.player.PlayerResolution;
import net.enthusia.staff.domain.ports.DiscordModerationPersistenceStore.VersionedSubject;
import net.enthusia.staff.domain.ports.StaffNoteStore.StaffNote;
import net.enthusia.staff.domain.sanction.ActiveSanction;
import net.enthusia.staff.persistence.DiscordStaffReadRuntime;

/** Bounded aggregation of authoritative read-only moderation data for Discord panels. */
final class StaffModerationReadService {
    private static final int MAX_LINKED_ACCOUNTS = 32;
    private static final int PER_ACCOUNT_LIMIT = 8;
    private static final int PANEL_LIMIT = 8;

    interface ReadData {
        Optional<VersionedSubject> subjectForDiscord(DiscordUserId userId);

        Optional<VersionedSubject> subjectForMinecraft(UUID playerId);

        default Optional<VersionedSubject> subject(ModerationSubjectId subjectId) {
            return Optional.empty();
        }

        PlayerResolution resolvePlayer(String uuidOrUsername);

        Optional<PlayerIdentity> player(UUID playerId);

        long linkHistoryCountForDiscord(DiscordUserId userId);

        ModerationHistoryPage historyPage(
                UUID targetId,
                int page,
                int pageSize,
                HistoryQueryOptions options
        );

        default Map<String, Long> relevantCaseCounts(UUID targetId) {
            return Map.of();
        }

        List<CaseReview> recentCases(UUID targetId, int limit);

        default List<CaseReview> recentCases(ModerationSubjectId subjectId, int limit) {
            return List.of();
        }

        Optional<CaseReview> caseReview(CaseId caseId);

        List<ActiveSanction> activeSanctions(UUID targetId, Instant now);

        List<StaffNote> recentNotes(UUID targetId, int limit);

        default List<InvestigationNote> recentInvestigationNotes(ModerationSubjectId subjectId, int limit) {
            return List.of();
        }

        default List<InvestigationNote> recentInvestigationNotes(
                ModerationSubjectId subjectId,
                Optional<InvestigationNote.Visibility> visibility,
                int limit
        ) {
            if (visibility == null) {
                throw new IllegalArgumentException("investigation note visibility must be present");
            }
            return recentInvestigationNotes(subjectId, limit).stream()
                    .filter(note -> visibility.isEmpty() || note.visibility() == visibility.orElseThrow())
                    .limit(limit)
                    .toList();
        }
    }

    enum TargetKind {
        DISCORD,
        MINECRAFT
    }

    record Target(
            TargetKind kind,
            Optional<DiscordUserId> discordId,
            Optional<UUID> minecraftId,
            Optional<VersionedSubject> subject
    ) {
        Target {
            if (kind == null || discordId == null || minecraftId == null || subject == null) {
                throw new IllegalArgumentException("target fields must be present");
            }
        }
    }

    sealed interface MinecraftResolution {
        record Resolved(Target target) implements MinecraftResolution {
        }

        record Ambiguous(List<PlayerIdentity> matches, boolean truncated) implements MinecraftResolution {
            public Ambiguous(List<PlayerIdentity> matches, boolean truncated) {
                this.matches = List.copyOf(matches);
                this.truncated = truncated;
            }
        }

        record Missing() implements MinecraftResolution {
        }
    }

    record LinkedMinecraft(UUID playerId, Optional<String> username, PlayerPlatform platform, boolean main) {
    }

    record Snapshot(
            Target target,
            List<LinkedMinecraft> linkedMinecraft,
            List<ActiveSanction> activeMinecraftSanctions,
            List<ModerationHistoryEntry> recentHistory,
            long totalHistoryCount,
            Map<String, Long> relevantHistoryCounts,
            List<StaffNote> recentNotes,
            List<CaseReview> recentCases,
            long historicalLinkCount
    ) {
        Snapshot {
            linkedMinecraft = List.copyOf(linkedMinecraft);
            activeMinecraftSanctions = List.copyOf(activeMinecraftSanctions);
            recentHistory = List.copyOf(recentHistory);
            relevantHistoryCounts = Map.copyOf(relevantHistoryCounts);
            recentNotes = List.copyOf(recentNotes);
            recentCases = List.copyOf(recentCases);
            if (totalHistoryCount < 0 || historicalLinkCount < 0) {
                throw new IllegalArgumentException("snapshot counts must not be negative");
            }
        }
    }

    private record HistorySummary(List<ModerationHistoryEntry> entries, long totalEntries) {
        private HistorySummary {
            entries = List.copyOf(entries);
            if (totalEntries < 0) {
                throw new IllegalArgumentException("history total must not be negative");
            }
        }
    }

    static final class TooManyLinksException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TooManyLinksException() {
            super("moderation subject exceeds the bounded linked-account limit");
        }
    }

    private final ReadData data;
    private final Clock clock;

    StaffModerationReadService(DiscordStaffReadRuntime data, Clock clock) {
        this(new RuntimeReadData(data), clock);
    }

    StaffModerationReadService(ReadData data, Clock clock) {
        if (data == null || clock == null) {
            throw new IllegalArgumentException("read service dependencies must be present");
        }
        this.data = data;
        this.clock = clock;
    }

    Target discordTarget(DiscordUserId userId) {
        if (userId == null) {
            throw new IllegalArgumentException("Discord target must be present");
        }
        return checked(new Target(
                TargetKind.DISCORD,
                Optional.of(userId),
                Optional.empty(),
                data.subjectForDiscord(userId)
        ));
    }

    MinecraftResolution resolveMinecraft(String input) {
        PlayerResolution resolution = data.resolvePlayer(input);
        if (resolution instanceof PlayerResolution.Missing) {
            return new MinecraftResolution.Missing();
        }
        if (resolution instanceof PlayerResolution.Ambiguous ambiguous) {
            return new MinecraftResolution.Ambiguous(ambiguous.matches(), ambiguous.truncated());
        }
        PlayerResolution.Resolved resolved = (PlayerResolution.Resolved) resolution;
        return new MinecraftResolution.Resolved(minecraftTarget(resolved.identity().playerId()));
    }

    Optional<String> minecraftChatUsername(UUID playerId) {
        if (playerId == null) {
            return Optional.empty();
        }
        try {
            return data.player(playerId).flatMap(PlayerIdentity::currentUsername);
        } catch (RuntimeException ignored) {
            // Chat is best-effort. Never block delivery on an unavailable identity DB.
            return Optional.empty();
        }
    }

    Target minecraftTarget(UUID playerId) {
        if (playerId == null) {
            throw new IllegalArgumentException("Minecraft target must be present");
        }
        Optional<VersionedSubject> subject = data.subjectForMinecraft(playerId);
        Optional<DiscordUserId> discord = subject
                .flatMap(value -> value.subject().discordUserIds().stream().findFirst());
        return checked(new Target(
                TargetKind.MINECRAFT,
                discord,
                Optional.of(playerId),
                subject
        ));
    }

    Optional<CaseReview> caseReview(CaseId caseId) {
        return data.caseReview(caseId);
    }

    Target caseTarget(CaseReview review) {
        if (review == null) {
            throw new IllegalArgumentException("case review must be present");
        }
        if (review.subjectId().isEmpty()) {
            return review.minecraftTargetId()
                    .map(this::minecraftTarget)
                    .orElseThrow(() -> new IllegalStateException("case has no moderation subject"));
        }
        ModerationSubjectId subjectId = review.subjectId().orElseThrow();
        VersionedSubject subject = data.subject(subjectId)
                .orElseThrow(() -> new IllegalStateException("case moderation subject is unavailable"));
        Optional<DiscordUserId> discord = subject.subject().discordUserIds().stream().findFirst();
        if (review.minecraftTargetId().isPresent()) {
            return checked(new Target(
                    TargetKind.MINECRAFT, discord, review.minecraftTargetId(), Optional.of(subject)));
        }
        DiscordUserId discordOnly = discord
                .orElseThrow(() -> new IllegalStateException("Discord-only case has no Discord identity"));
        return checked(new Target(
                TargetKind.DISCORD, Optional.of(discordOnly), Optional.empty(), Optional.of(subject)));
    }

    List<InvestigationNote> investigationNotes(Target target, StaffRank viewerRank) {
        Target checkedTarget = checked(target);
        if (viewerRank == null || checkedTarget.subject().isEmpty()) {
            return List.of();
        }
        ModerationSubjectId subjectId = checkedTarget.subject().orElseThrow().subject().subjectId();
        boolean management = viewerRank == StaffRank.ADMIN || viewerRank == StaffRank.FOUNDER;
        Optional<InvestigationNote.Visibility> visibility = management
                ? Optional.empty() : Optional.of(InvestigationNote.Visibility.STAFF);
        return data.recentInvestigationNotes(subjectId, visibility, PANEL_LIMIT).stream()
                .filter(note -> management || note.visibility() == InvestigationNote.Visibility.STAFF)
                .limit(PANEL_LIMIT)
                .toList();
    }

    Snapshot snapshot(Target target) {
        Target checkedTarget = checked(target);
        if (checkedTarget.subject().isEmpty()) {
            return emptySnapshot(checkedTarget);
        }
        ModerationSubject subject = checkedTarget.subject().orElseThrow().subject();
        Set<UUID> accountIds = subject.minecraftAccountIds();
        HistorySummary history = historySummary(accountIds);
        Instant now = clock.instant();
        return new Snapshot(
                checkedTarget,
                linkedAccounts(subject, accountIds),
                activeSanctions(accountIds, now),
                history.entries(),
                history.totalEntries(),
                relevantHistoryCounts(accountIds),
                recentNotes(accountIds),
                recentCases(subject, accountIds),
                historicalLinkCount(checkedTarget)
        );
    }

    private static Snapshot emptySnapshot(Target target) {
        return new Snapshot(target, List.of(), List.of(), List.of(), 0L, Map.of(), List.of(), List.of(), 0L);
    }

    private List<LinkedMinecraft> linkedAccounts(ModerationSubject subject, Set<UUID> accountIds) {
        return accountIds.stream()
                .map(id -> linkedAccount(subject, id))
                .sorted(Comparator.comparing(
                        value -> PlayerNames.display(value.username().orElse(null)),
                        String.CASE_INSENSITIVE_ORDER
                ))
                .toList();
    }

    private List<ActiveSanction> activeSanctions(Set<UUID> accountIds, Instant now) {
        return accountIds.stream()
                .flatMap(id -> data.activeSanctions(id, now).stream())
                .sorted(Comparator.comparing(ActiveSanction::issuedAt).reversed())
                .limit(PANEL_LIMIT)
                .toList();
    }

    private HistorySummary historySummary(Set<UUID> accountIds) {
        List<ModerationHistoryPage> pages = accountIds.stream().map(this::historyPage).toList();
        List<ModerationHistoryEntry> entries = pages.stream()
                .flatMap(page -> page.entries().stream())
                .sorted(Comparator.comparing(ModerationHistoryEntry::occurredAt).reversed())
                .limit(PANEL_LIMIT)
                .toList();
        long total = pages.stream().mapToLong(ModerationHistoryPage::totalEntries).sum();
        return new HistorySummary(entries, total);
    }

    private Map<String, Long> relevantHistoryCounts(Set<UUID> accountIds) {
        Map<String, Long> totals = new TreeMap<>();
        for (UUID accountId : accountIds) {
            data.relevantCaseCounts(accountId).forEach((family, count) ->
                    totals.merge(family, count, (left, right) -> Math.addExact(left, right)));
        }
        return Map.copyOf(totals);
    }

    private List<StaffNote> recentNotes(Set<UUID> accountIds) {
        return accountIds.stream()
                .flatMap(id -> data.recentNotes(id, PER_ACCOUNT_LIMIT).stream())
                .sorted(Comparator.comparing(StaffNote::createdAt).reversed())
                .limit(PANEL_LIMIT)
                .toList();
    }

    private List<CaseReview> recentCases(ModerationSubject subject, Set<UUID> accountIds) {
        LinkedHashMap<CaseId, CaseReview> unique = new LinkedHashMap<>();
        data.recentCases(subject.subjectId(), PANEL_LIMIT).forEach(review -> unique.put(review.caseId(), review));
        accountIds.stream()
                .flatMap(id -> data.recentCases(id, PER_ACCOUNT_LIMIT).stream())
                .forEach(review -> unique.putIfAbsent(review.caseId(), review));
        return unique.values().stream()
                .sorted(Comparator.comparing(CaseReview::issuedAt).reversed())
                .limit(PANEL_LIMIT)
                .toList();
    }

    private long historicalLinkCount(Target target) {
        return target.discordId().map(data::linkHistoryCountForDiscord).orElse(0L);
    }

    private ModerationHistoryPage historyPage(UUID playerId) {
        return data.historyPage(
                playerId,
                1,
                PER_ACCOUNT_LIMIT,
                HistoryQueryOptions.publicStaffView(true, true)
        );
    }

    private LinkedMinecraft linkedAccount(ModerationSubject subject, UUID playerId) {
        Optional<PlayerIdentity> identity = data.player(playerId);
        boolean main = subject.mainMinecraftAccount()
                .map(account -> account.playerId().equals(playerId))
                .orElse(false);
        return identity
                .map(value -> new LinkedMinecraft(
                        playerId,
                        value.currentUsername(),
                        value.platform(),
                        main
                ))
                .orElseGet(() -> new LinkedMinecraft(
                        playerId,
                        Optional.empty(),
                        PlayerPlatform.UNKNOWN,
                        main
                ));
    }

    private Target checked(Target target) {
        if (target == null) {
            throw new IllegalArgumentException("target must be present");
        }
        target.subject().ifPresent(subject -> {
            if (subject.subject().minecraftAccountIds().size() > MAX_LINKED_ACCOUNTS) {
                throw new TooManyLinksException();
            }
        });
        return target;
    }

    private static final class RuntimeReadData implements ReadData {
        private final DiscordStaffReadRuntime runtime;

        private RuntimeReadData(DiscordStaffReadRuntime runtime) {
            if (runtime == null) {
                throw new IllegalArgumentException("read runtime must be present");
            }
            this.runtime = runtime;
        }

        @Override
        public Optional<VersionedSubject> subjectForDiscord(DiscordUserId userId) {
            return runtime.subjectForDiscord(userId);
        }

        @Override
        public Optional<VersionedSubject> subjectForMinecraft(UUID playerId) {
            return runtime.subjectForMinecraft(playerId);
        }

        @Override
        public Optional<VersionedSubject> subject(ModerationSubjectId subjectId) {
            return runtime.subject(subjectId);
        }

        @Override
        public PlayerResolution resolvePlayer(String uuidOrUsername) {
            return runtime.resolvePlayer(uuidOrUsername);
        }

        @Override
        public Optional<PlayerIdentity> player(UUID playerId) {
            return runtime.player(playerId);
        }

        @Override
        public long linkHistoryCountForDiscord(DiscordUserId userId) {
            return runtime.linkHistoryCountForDiscord(userId);
        }

        @Override
        public ModerationHistoryPage historyPage(
                UUID targetId,
                int page,
                int pageSize,
                HistoryQueryOptions options
        ) {
            return runtime.historyPage(targetId, page, pageSize, options);
        }

        @Override
        public Map<String, Long> relevantCaseCounts(UUID targetId) {
            return runtime.relevantCaseCounts(targetId);
        }

        @Override
        public List<CaseReview> recentCases(UUID targetId, int limit) {
            return runtime.recentCases(targetId, limit);
        }

        @Override
        public List<CaseReview> recentCases(ModerationSubjectId subjectId, int limit) {
            return runtime.recentCases(subjectId, limit);
        }

        @Override
        public Optional<CaseReview> caseReview(CaseId caseId) {
            return runtime.caseReview(caseId);
        }

        @Override
        public List<ActiveSanction> activeSanctions(UUID targetId, Instant now) {
            return runtime.activeSanctions(targetId, now);
        }

        @Override
        public List<StaffNote> recentNotes(UUID targetId, int limit) {
            return runtime.recentNotes(targetId, limit);
        }

        @Override
        public List<InvestigationNote> recentInvestigationNotes(ModerationSubjectId subjectId, int limit) {
            return runtime.recentInvestigationNotes(subjectId, limit);
        }

        @Override
        public List<InvestigationNote> recentInvestigationNotes(
                ModerationSubjectId subjectId,
                Optional<InvestigationNote.Visibility> visibility,
                int limit
        ) {
            return runtime.recentInvestigationNotes(subjectId, visibility, limit);
        }
    }
}
