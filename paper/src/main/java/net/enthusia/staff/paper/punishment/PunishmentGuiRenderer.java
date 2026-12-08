package net.enthusia.staff.paper.punishment;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.enthusia.staff.domain.application.PunishmentAssessment;
import net.enthusia.staff.domain.application.PunishmentDraft;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.casefile.CaseReview;
import net.enthusia.staff.domain.escalation.PunishmentStep;
import net.enthusia.staff.domain.escalation.ReasonPolicy;
import net.enthusia.staff.domain.player.PlayerIdentity;
import net.enthusia.staff.domain.player.PlayerNames;
import net.enthusia.staff.domain.history.ModerationHistoryEntry;
import net.enthusia.staff.domain.sanction.ActiveSanction;
import net.enthusia.staff.domain.sanction.SanctionLength;
import net.enthusia.staff.domain.sanction.SanctionSpec;
import net.enthusia.staff.paper.presentation.StaffMessageStyle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

final class PunishmentGuiRenderer {
    static final int CONTENT_START = 9;
    static final int CONTENT_SIZE = 36;
    static final int PREVIOUS_SLOT = 45;
    static final int HISTORY_SLOT = 46;
    static final int BACK_SLOT = 47;
    static final int CONFIRM_SLOT = 49;
    static final int SEARCH_SLOT = 50;
    static final int CLOSE_SLOT = 51;
    static final int NEXT_SLOT = 53;
    static final int TARGET_REFRESH_SLOT = 49;
    static final int TARGET_CLOSE_SLOT = 51;
    static final int SUMMARY_HISTORY_SLOT = 2;
    static final int VISIBILITY_SLOT = 37;
    static final int NOTE_SLOT = 39;

    private static final int TARGET_SLOT = 4;
    private static final int ACTIVE_SANCTIONS_SLOT = 6;
    private static final int REPORTS_SLOT = 8;
    private static final int HIGH_SEVERITY_THRESHOLD = 75;
    private static final int EXTREME_SEVERITY_THRESHOLD = 90;
    private static final int MODERATE_SEVERITY_THRESHOLD = 40;
    private static final int MAX_HEADER_SANCTIONS = 4;
    private static final int MAX_LADDER_SLOTS = 18;
    private static final int MAX_HISTORY_REASON_LENGTH = 64;
    private static final int[] CATEGORY_GRID = {20, 22, 24, 29, 31, 33, 40};
    private static final int FIRST_HISTORY_PAGE = 1;
    private static final String CLOSE_LABEL = "Close";
    private static final List<String> SUCCESS_STATUS_TERMS =
            List.of("active", "applied", "complete", "approved");
    private static final List<String> FAILURE_STATUS_TERMS =
            List.of("fail", "reject", "denied", "overturn", "revoke");
    private static final List<String> FINISHED_STATUS_TERMS = List.of("expired", "ended");
    private static final DateTimeFormatter DATE = DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.SHORT)
            .withLocale(Locale.US);

    private final PunishmentGuiCatalog catalog;

    PunishmentGuiRenderer(PunishmentGuiCatalog catalog) {
        if (catalog == null) {
            throw new IllegalArgumentException("punishment GUI catalog must be present");
        }
        this.catalog = catalog;
    }

    Inventory render(PunishmentGuiState state, Actor actor) {
        PunishmentGuiHolder holder = new PunishmentGuiHolder(state);
        Inventory inventory = Bukkit.createInventory(holder, 54, title(state));
        holder.attach(inventory);
        fill(inventory);
        renderHeader(inventory, state);
        if (state instanceof PunishmentGuiState.Categories categories) {
            renderCategories(inventory, categories, actor);
        } else if (state instanceof PunishmentGuiState.Reasons reasons) {
            renderReasons(inventory, reasons, actor);
        } else if (state instanceof PunishmentGuiState.Search search) {
            renderSearch(inventory, search, actor);
        } else if (state instanceof PunishmentGuiState.Review review) {
            renderReview(inventory, review, actor);
        } else if (state instanceof PunishmentGuiState.History history) {
            renderHistory(inventory, history);
        }
        return inventory;
    }

    Inventory renderTargetPicker(UUID viewerId, List<Player> targets, int page, String commandName) {
        List<Player> sorted = targets.stream()
                .sorted(java.util.Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER))
                .toList();
        List<PunishmentTargetPickerHolder.Target> pickerTargets = sorted.stream()
                .map(player -> new PunishmentTargetPickerHolder.Target(player.getUniqueId(), player.getName()))
                .toList();
        PunishmentTargetPickerHolder holder = new PunishmentTargetPickerHolder(
                viewerId, commandName, page, pickerTargets
        );
        Inventory inventory = Bukkit.createInventory(
                holder,
                54,
                Component.text("Punish · Select Player", StaffMessageStyle.THEME_GOLD)
        );
        holder.attach(inventory);
        fill(inventory);
        renderTargetPickerHeader(inventory, page, sorted.size());
        renderTargetEntries(inventory, sorted, page);
        renderTargetPickerFooter(inventory, page, sorted.size());
        return inventory;
    }

    private void renderCategories(Inventory inventory, PunishmentGuiState.Categories state, Actor actor) {
        List<PunishmentGuiCategory> categories = catalog.categories(actor, state.commandName());
        for (int index = 0; index < categories.size(); index++) {
            PunishmentGuiCategory category = categories.get(index);
            List<ReasonPolicy> reasons = catalog.reasons(actor, state.commandName(), category.id());
            inventory.setItem(categorySlot(index, categories.size()), item(
                    category.material(),
                    category.title(),
                    category.color(),
                    categoryLore(state.overview(), category, reasons)
            ));
        }
        if (categories.isEmpty()) {
            emptyState(inventory, "No punishment categories available",
                    "Your current rank and route have no selectable configured reasons.");
        } else {
            inventory.setItem(13, item(
                    Material.OAK_SIGN,
                    "Choose a Category",
                    StaffMessageStyle.THEME_COPPER,
                    List.of(
                            Component.text("Pick what happened, not the punishment.", StaffMessageStyle.THEME_CREAM),
                            Component.text("Each category contains exact rule violations.", StaffMessageStyle.THEME_MUTED),
                            Component.text("Or use Search below to find one directly.", StaffMessageStyle.THEME_MUTED)
                    )
            ));
        }
        inventory.setItem(48, pageLabel("Categories", categories.size(), categories.size(), 0));
        footerHistory(inventory);
        inventory.setItem(SEARCH_SLOT, searchButton());
        inventory.setItem(CLOSE_SLOT, button(Material.BARRIER, CLOSE_LABEL, StaffMessageStyle.THEME_CRIMSON));
    }

    static int categorySlot(int index, int total) {
        if (total < 1 || total > CATEGORY_GRID.length || index < 0 || index >= total) {
            return -1;
        }
        return CATEGORY_GRID[index];
    }

    static int categoryIndex(int slot, int total) {
        for (int index = 0; index < total; index++) {
            if (categorySlot(index, total) == slot) {
                return index;
            }
        }
        return -1;
    }

    private static List<Component> categoryLore(
            PunishmentGuiOverview overview,
            PunishmentGuiCategory category,
            List<ReasonPolicy> reasons
    ) {
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text(category.description(), StaffMessageStyle.THEME_MUTED));
        lore.add(Component.empty());
        lore.add(Component.text(reasons.size() + (reasons.size() == 1 ? " specific reason" : " specific reasons"),
                category.color()).decoration(TextDecoration.BOLD, true));
        List<ReasonPolicy> examples = categoryExamples(reasons);
        if (!examples.isEmpty()) {
            lore.add(Component.text("INCLUDES", StaffMessageStyle.THEME_MUTED)
                    .decoration(TextDecoration.BOLD, true));
            examples.stream().limit(2).forEach(policy ->
                    lore.add(Component.text(" • " + compact(policy.publicReason(), 42), StaffMessageStyle.THEME_CREAM)));
        }
        int recentCases = reasons.stream().map(ReasonPolicy::family).distinct()
                .mapToInt(overview::familyCaseCount).sum();
        if (overview.casesAvailable() && recentCases > 0) {
            lore.add(Component.text("Recent cases in these families: " + recentCases
                    + (overview.recentCasesTruncated() ? "+" : ""), StaffMessageStyle.THEME_GOLD));
        }
        lore.add(Component.empty());
        lore.add(Component.text("Click to browse exact violations", StaffMessageStyle.THEME_GOLD));
        return List.copyOf(lore);
    }

    private static List<ReasonPolicy> categoryExamples(List<ReasonPolicy> reasons) {
        List<ReasonPolicy> examples = new ArrayList<>(3);
        Set<String> representedFamilies = new HashSet<>();
        for (ReasonPolicy policy : reasons) {
            if (representedFamilies.add(policy.family())) {
                examples.add(policy);
            }
            if (examples.size() == 3) {
                return List.copyOf(examples);
            }
        }
        for (ReasonPolicy policy : reasons) {
            if (!examples.contains(policy)) {
                examples.add(policy);
            }
            if (examples.size() == 3) {
                break;
            }
        }
        return List.copyOf(examples);
    }

    private void renderReasons(Inventory inventory, PunishmentGuiState.Reasons state, Actor actor) {
        List<ReasonPolicy> reasons = catalog.reasons(actor, state.commandName(), state.categoryId());
        int offset = state.page() * CONTENT_SIZE;
        for (int index = 0; index < CONTENT_SIZE && offset + index < reasons.size(); index++) {
            ReasonPolicy policy = reasons.get(offset + index);
            inventory.setItem(
                    CONTENT_START + index,
                    item(reasonMaterial(policy), policy.publicReason(), reasonNameColor(policy), reasonLore(policy, state.overview()))
            );
        }
        if (reasons.isEmpty()) {
            emptyState(inventory, "No exact reasons available", "Return to categories and select another group.");
        }
        pageControls(inventory, state.page(), reasons.size());
        inventory.setItem(48, pageLabel("Reasons", reasons.size(), CONTENT_SIZE, state.page()));
        footerHistory(inventory);
        inventory.setItem(SEARCH_SLOT, searchButton());
        inventory.setItem(BACK_SLOT, button(Material.ARROW, "Back · Categories", StaffMessageStyle.THEME_COPPER));
        inventory.setItem(CLOSE_SLOT, button(Material.BARRIER, CLOSE_LABEL, StaffMessageStyle.THEME_CRIMSON));
    }

    private void renderSearch(Inventory inventory, PunishmentGuiState.Search state, Actor actor) {
        List<ReasonPolicy> results = catalog.search(actor, state.commandName(), state.query());
        int offset = state.page() * CONTENT_SIZE;
        for (int index = 0; index < CONTENT_SIZE && offset + index < results.size(); index++) {
            ReasonPolicy policy = results.get(offset + index);
            List<Component> lore = java.util.stream.Stream.concat(
                    reasonLore(policy, state.overview()).stream(),
                    java.util.stream.Stream.of(Component.text("Category: "
                            + PunishmentGuiCategory.forFamily(policy.family()).title(),
                            StaffMessageStyle.THEME_MUTED))
            ).toList();
            inventory.setItem(CONTENT_START + index, item(
                    reasonMaterial(policy), policy.publicReason(), reasonNameColor(policy), lore
            ));
        }
        if (results.isEmpty()) {
            emptyState(inventory, "No matching reasons", "Click Search to try different words.");
        }
        pageControls(inventory, state.page(), results.size());
        inventory.setItem(48, pageLabel("Matches", results.size(), CONTENT_SIZE, state.page()));
        footerHistory(inventory);
        inventory.setItem(BACK_SLOT, button(Material.ARROW, "Back to Categories", StaffMessageStyle.THEME_COPPER));
        inventory.setItem(SEARCH_SLOT, searchButton());
        inventory.setItem(CLOSE_SLOT, button(Material.BARRIER, CLOSE_LABEL, StaffMessageStyle.THEME_CRIMSON));
    }

    private static ItemStack searchButton() {
        return item(Material.COMPASS, "Search All Reasons", StaffMessageStyle.THEME_COPPER, List.of(
                Component.text("Find a specific reason by name, ID or example.", StaffMessageStyle.THEME_MUTED),
                Component.text("Type privately in the next chat prompt.", StaffMessageStyle.THEME_GOLD)
        ));
    }

    private void renderReview(Inventory inventory, PunishmentGuiState.Review state, Actor actor) {
        PunishmentDraft draft = state.draft();
        Optional<PunishmentAssessment> assessment = state.assessment();
        ReasonPolicy policy = assessment.map(PunishmentAssessment::policy)
                .orElseGet(() -> catalog.find(draft.reasonId()).orElse(null));

        inventory.setItem(10, reasonReviewItem(draft, policy));
        inventory.setItem(12, escalationItem(state));
        inventory.setItem(14, recommendationItem(state, policy));
        inventory.setItem(16, safetyItem(state, catalog.activeVersion()));
        if (assessment.isPresent()) {
            renderLadder(inventory, assessment.orElseThrow());
        } else if (policy != null) {
            renderLadder(inventory, policy.steps(), draft.expectation().stepOrdinal(), true);
        }

        inventory.setItem(VISIBILITY_SLOT, visibilityItem(draft));
        inventory.setItem(NOTE_SLOT, noteItem(draft));
        inventory.setItem(41, historySummaryItem(state));
        inventory.setItem(43, authorityItem(actor, policy));

        inventory.setItem(BACK_SLOT, button(Material.ARROW, "Back · Reasons", StaffMessageStyle.THEME_COPPER));
        footerHistory(inventory);
        inventory.setItem(CONFIRM_SLOT, policy == null
                ? item(Material.GRAY_DYE, "Reason Unavailable", StaffMessageStyle.THEME_CRIMSON,
                        List.of(Component.text("Go back and choose a current reason.", StaffMessageStyle.THEME_GOLD)))
                : item(Material.LIME_CONCRETE, "Submit Punishment", NamedTextColor.GREEN,
                        List.of(
                                Component.text("Applies this sanction or requests approval", StaffMessageStyle.THEME_CREAM),
                                Component.text("depending on your rank.", StaffMessageStyle.THEME_MUTED),
                                Component.text("The reason and outcome are checked again.", StaffMessageStyle.THEME_MUTED)
                        )));
        inventory.setItem(CLOSE_SLOT, item(
                Material.BARRIER,
                "Save Draft & Close",
                StaffMessageStyle.THEME_CRIMSON,
                List.of(Component.text("The draft remains resumable for its configured lifetime.", StaffMessageStyle.THEME_MUTED))
        ));
    }

    private void renderHistory(Inventory inventory, PunishmentGuiState.History state) {
        List<ModerationHistoryEntry> entries = state.history().entries();
        for (int index = 0; index < entries.size() && index < CONTENT_SIZE; index++) {
            inventory.setItem(
                    CONTENT_START + index,
                    historyEntryItem(entries.get(index), state.overview(), state.sensitiveHistory())
            );
        }
        if (!state.available()) {
            emptyState(inventory, "Punishment history unavailable", "Moderation history could not be loaded right now.");
        } else if (entries.isEmpty()) {
            emptyState(inventory, "No punishment history", "No moderation timeline entries are recorded for this player.");
        }
        int page = state.history().page();
        int totalPages = state.history().totalPages();
        if (page > FIRST_HISTORY_PAGE) {
            inventory.setItem(PREVIOUS_SLOT, button(Material.ARROW, "Previous History Page", StaffMessageStyle.THEME_COPPER));
        }
        if (page < totalPages) {
            inventory.setItem(NEXT_SLOT, button(Material.ARROW, "Next History Page", StaffMessageStyle.THEME_COPPER));
        }
        inventory.setItem(BACK_SLOT, button(Material.ARROW, "Back", StaffMessageStyle.THEME_COPPER));
        inventory.setItem(48, pageLabel("History", state.history().totalEntries(),
                CONTENT_SIZE, Math.max(0, page - 1)));
        inventory.setItem(CLOSE_SLOT, button(Material.BARRIER, CLOSE_LABEL, StaffMessageStyle.THEME_CRIMSON));
    }

    private void renderHeader(Inventory inventory, PunishmentGuiState state) {
        inventory.setItem(0, workflowItem(state));
        inventory.setItem(SUMMARY_HISTORY_SLOT, historyHeaderItem(state));
        inventory.setItem(TARGET_SLOT, targetItem(state));
        inventory.setItem(ACTIVE_SANCTIONS_SLOT, activeSanctionsItem(state.overview()));
        inventory.setItem(REPORTS_SLOT, reportsItem(state.overview()));
    }

    private static ItemStack workflowItem(PunishmentGuiState state) {
        String phase = state instanceof PunishmentGuiState.Categories ? "Choose Category"
                : state instanceof PunishmentGuiState.Reasons ? "Choose Exact Reason"
                : state instanceof PunishmentGuiState.Search ? "Search Exact Reasons"
                : state instanceof PunishmentGuiState.Review ? "Review & Submit"
                : "View History";
        boolean reviewing = state instanceof PunishmentGuiState.Review;
        return item(Material.KNOWLEDGE_BOOK,
                "Punishment | " + phase,
                StaffMessageStyle.THEME_COPPER,
                List.of(
                        Component.text("1  Choose what happened", StaffMessageStyle.THEME_CREAM),
                        Component.text("2  Review the calculated outcome", StaffMessageStyle.THEME_CREAM),
                        Component.text("3  Submit or request approval", StaffMessageStyle.THEME_CREAM),
                        Component.text(reviewing
                                        ? "Check the player, reason and sanctions before submitting."
                                        : "No punishment happens when browsing.",
                                NamedTextColor.GREEN)
                ));
    }

    private static ItemStack historyHeaderItem(PunishmentGuiState state) {
        PunishmentGuiOverview overview = state.overview();
        List<Component> lore = new ArrayList<>();
        boolean historyAvailable = !(state instanceof PunishmentGuiState.History history)
                ? overview.historyAvailable()
                : history.available();
        if (!historyAvailable) {
            lore.add(Component.text("Timeline: unavailable", StaffMessageStyle.THEME_CRIMSON));
        } else {
            lore.add(Component.text("History events: " + overview.totalHistoryEntries(), StaffMessageStyle.THEME_CREAM));
        }
        if (!overview.casesAvailable()) {
            lore.add(Component.text("Recent cases: unavailable", StaffMessageStyle.THEME_CRIMSON));
        } else {
            lore.add(Component.text(
                    "Recent punishments: " + overview.recentCases().size()
                            + (overview.recentCasesTruncated() ? "+" : ""),
                    StaffMessageStyle.THEME_MUTED
            ));
            lore.add(Component.text("Recent warnings: " + overview.recentWarningCount(), StaffMessageStyle.THEME_MUTED));
            overview.latestCase().ifPresent(review -> lore.add(Component.text(
                    "Last: " + compact(review.publicReason(), 42),
                    StaffMessageStyle.THEME_MUTED
            )));
        }
        lore.add(Component.text("Click to view the full history", StaffMessageStyle.THEME_GOLD));
        return item(Material.BOOK, "Punishment History", StaffMessageStyle.THEME_COPPER, lore);
    }

    private static ItemStack targetItem(PunishmentGuiState state) {
        boolean online = Bukkit.getPlayer(state.target().playerId()) != null;
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Platform: " + state.target().platform(), StaffMessageStyle.THEME_MUTED));
        lore.add(booleanLine("Online", online));
        lore.add(Component.text("Last seen: " + formatInstant(state.target().lastSeenAt(), state.overview()),
                StaffMessageStyle.THEME_MUTED));
        return playerHead(
                state.target().playerId(),
                targetName(state.target()),
                StaffMessageStyle.THEME_CREAM,
                lore
        );
    }

    private static ItemStack activeSanctionsItem(PunishmentGuiOverview overview) {
        List<Component> lore = new ArrayList<>();
        if (!overview.sanctionsAvailable()) {
            lore.add(Component.text("Active sanctions: unavailable", StaffMessageStyle.THEME_CRIMSON));
            return item(Material.IRON_BARS, "Active Sanctions", StaffMessageStyle.THEME_CRIMSON, lore);
        }
        if (overview.activeSanctions().isEmpty()) {
            lore.add(Component.text("None", NamedTextColor.GREEN));
        } else {
            lore.add(Component.text("Count: " + overview.activeSanctions().size(), StaffMessageStyle.THEME_CRIMSON));
            overview.activeSanctions().stream().limit(MAX_HEADER_SANCTIONS)
                    .forEach(sanction -> lore.add(activeSanctionLine(sanction, overview)));
            if (overview.activeSanctions().size() > MAX_HEADER_SANCTIONS) {
                lore.add(Component.text("… +" + (overview.activeSanctions().size() - MAX_HEADER_SANCTIONS) + " more",
                        StaffMessageStyle.THEME_MUTED));
            }
        }
        return item(Material.IRON_BARS, "Active Sanctions",
                overview.activeSanctions().isEmpty() ? NamedTextColor.GREEN : StaffMessageStyle.THEME_CRIMSON, lore);
    }

    private static ItemStack reportsItem(PunishmentGuiOverview overview) {
        List<Component> lore = new ArrayList<>();
        if (!overview.reportsAvailable()) {
            lore.add(Component.text("Open reports: unavailable", StaffMessageStyle.THEME_CRIMSON));
        } else {
            String count = overview.activeReportCount() + (overview.activeReportsTruncated() ? "+" : "");
            TextColor color = overview.activeReportCount() == 0 ? NamedTextColor.GREEN : StaffMessageStyle.THEME_GOLD;
            lore.add(Component.text("Open reports: " + count, color));
        }
        lore.add(Component.text("Use /reports to review details.", StaffMessageStyle.THEME_MUTED));
        return item(Material.PAPER, "Open Reports", StaffMessageStyle.THEME_GOLD, lore);
    }

    private static List<Component> reasonLore(ReasonPolicy policy, PunishmentGuiOverview overview) {
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Severity: " + severityLabel(policy.severity())
                + " (" + policy.severity() + ")", severityColor(policy.severity())));
        lore.add(Component.text("Required rank: " + humanize(policy.requiredRank().name()),
                StaffMessageStyle.THEME_MUTED));
        if (overview.casesAvailable() && overview.exactCaseCount(policy.id()) > 0) {
            lore.add(Component.text("Recent cases: " + overview.exactCaseCount(policy.id())
                            + (overview.recentCasesTruncated() ? "+" : ""), StaffMessageStyle.THEME_GOLD));
        }
        lore.add(Component.text("First step without history: "
                + compact(policy.steps().getFirst().label(), 35), StaffMessageStyle.THEME_MUTED));
        if (!policy.examples().isEmpty()) {
            lore.add(Component.text("Example: " + compact(policy.examples().getFirst(), 48),
                    StaffMessageStyle.THEME_MUTED));
        }
        lore.add(Component.text("ID: " + policy.id(), StaffMessageStyle.THEME_MUTED));
        lore.add(Component.text("Click to calculate this player's outcome", StaffMessageStyle.THEME_GOLD));
        return List.copyOf(lore);
    }

    private ItemStack reasonReviewItem(PunishmentDraft draft, ReasonPolicy policy) {
        var descriptor = catalog.describe(draft.reasonId());
        List<Component> lore = new ArrayList<>(PunishmentReasonPresentation.lore(draft.reasonId(), descriptor));
        if (policy != null) {
            lore.add(Component.text(
                    "Category: " + PunishmentGuiCategory.forFamily(policy.family()).title(), StaffMessageStyle.THEME_MUTED
            ));
            lore.add(Component.text(
                    "Severity: " + severityLabel(policy.severity()),
                    severityColor(policy.severity())
            ));
        }
        return item(
                Material.WRITABLE_BOOK,
                PunishmentReasonPresentation.name(descriptor),
                policy == null ? StaffMessageStyle.THEME_CREAM : reasonNameColor(policy),
                lore
        );
    }

    private static ItemStack escalationItem(PunishmentGuiState.Review state) {
        List<Component> lore = new ArrayList<>();
        PunishmentAssessment assessment = state.assessment().orElse(null);
        if (assessment == null) {
            lore.add(Component.text("Past case details are unavailable for this saved draft.",
                    StaffMessageStyle.THEME_GOLD));
            return item(Material.PRISMARINE_CRYSTALS, "02 | Prior History", StaffMessageStyle.THEME_COPPER, lore);
        }
        int contributing = (int) assessment.escalation().contributions().stream()
                .filter(value -> value.effective() > 0)
                .count();
        int decayed = (int) assessment.escalation().contributions().stream()
                .filter(value -> value.decayedBy() > 0)
                .count();
        lore.add(Component.text("Past cases counted: " + contributing, NamedTextColor.GREEN));
        if (decayed > 0) {
            lore.add(Component.text("Older cases discounted: " + decayed, StaffMessageStyle.THEME_COPPER));
        }
        lore.add(Component.text("The outcome below accounts for this history.", StaffMessageStyle.THEME_MUTED));
        return item(Material.PRISMARINE_CRYSTALS, "02 | Prior History", StaffMessageStyle.THEME_COPPER, lore);
    }

    private static ItemStack recommendationItem(
            PunishmentGuiState.Review state,
            ReasonPolicy policy
    ) {
        PunishmentDraft draft = state.draft();
        int total = policy == null ? 0 : policy.steps().size();
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text(
                "Step " + (draft.expectation().stepOrdinal() + 1) + (total > 0 ? "/" + total : ""),
                StaffMessageStyle.THEME_GOLD
        ));
        lore.add(Component.text(describe(draft.expectation().sanctions()), StaffMessageStyle.THEME_CREAM));
        lore.add(Component.text("This is what confirmation will submit.", StaffMessageStyle.THEME_MUTED));
        return item(Material.GOLD_INGOT, "03 | Recommended Outcome", StaffMessageStyle.THEME_GOLD, lore);
    }

    private static ItemStack safetyItem(PunishmentGuiState.Review state, String activePolicyVersion) {
        boolean currentVersion = state.draft().expectation().configurationVersion().equals(activePolicyVersion);
        return item(
                Material.CLOCK,
                "04 | Draft & Policy",
                StaffMessageStyle.THEME_COPPER,
                List.of(
                        Component.text("Expires: " + formatInstant(state.draft().expiresAt(), state.overview()),
                                StaffMessageStyle.THEME_MUTED),
                        Component.text(currentVersion ? "Matches the current rules"
                                        : "Rules changed; confirm will recheck this draft",
                                currentVersion ? NamedTextColor.GREEN : StaffMessageStyle.THEME_GOLD),
                        Component.text("You can resume this draft after leaving.", StaffMessageStyle.THEME_MUTED)
                )
        );
    }

    private static ItemStack visibilityItem(PunishmentDraft draft) {
        boolean publicCase = draft.visibility() == net.enthusia.staff.domain.casefile.CaseVisibility.PUBLIC;
        return item(
                publicCase ? Material.LIME_DYE : Material.GRAY_DYE,
                publicCase ? "Public punishment (default)" : "Private punishment",
                publicCase ? NamedTextColor.GREEN : StaffMessageStyle.THEME_MUTED,
                List.of(
                        booleanLine("Public", publicCase),
                        Component.text(
                                publicCase ? "Click to make this case private." : "Click to make this case public.",
                                StaffMessageStyle.THEME_GOLD
                        )
                )
        );
    }

    private static ItemStack noteItem(PunishmentDraft draft) {
        List<Component> lore = new ArrayList<>();
        if (draft.internalExplanation().isBlank()) {
            lore.add(Component.text("No internal explanation entered.", StaffMessageStyle.THEME_CRIMSON));
        } else {
            lore.addAll(wrapped(draft.internalExplanation(), 48, 3, StaffMessageStyle.THEME_MUTED));
        }
        lore.add(Component.text("Click to edit the private internal explanation.", StaffMessageStyle.THEME_GOLD));
        return item(Material.NAME_TAG, "Internal Explanation", StaffMessageStyle.THEME_COPPER, lore);
    }

    private static ItemStack historySummaryItem(PunishmentGuiState.Review state) {
        List<Component> lore = new ArrayList<>();
        if (state.overview().historyAvailable()) {
            lore.add(Component.text("History events: " + state.overview().totalHistoryEntries(), StaffMessageStyle.THEME_CREAM));
        } else {
            lore.add(Component.text("Timeline unavailable", StaffMessageStyle.THEME_CRIMSON));
        }
        state.overview().latestCase().ifPresent(review -> {
            lore.add(Component.text("Last case: " + compact(review.publicReason(), 48), StaffMessageStyle.THEME_MUTED));
            lore.add(Component.text("Issued: " + formatInstant(review.issuedAt(), state.overview()), StaffMessageStyle.THEME_MUTED));
        });
        lore.add(Component.text("Use History below for the full timeline.", StaffMessageStyle.THEME_GOLD));
        return item(Material.BOOK, "Relevant History", StaffMessageStyle.THEME_COPPER, lore);
    }

    private static ItemStack authorityItem(Actor actor, ReasonPolicy policy) {
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Your rank: " + humanize(actor.rank().name()), StaffMessageStyle.THEME_CREAM));
        if (policy != null) {
            lore.add(Component.text("Direct action requires: " + humanize(policy.requiredRank().name()),
                    StaffMessageStyle.THEME_MUTED));
        }
        lore.add(Component.text("If approval is needed, confirmation sends a request.", StaffMessageStyle.THEME_MUTED));
        return item(Material.SHIELD, "Authority", StaffMessageStyle.THEME_COPPER, lore);
    }

    private static void renderLadder(Inventory inventory, PunishmentAssessment assessment) {
        renderLadder(
                inventory,
                assessment.policy().steps(),
                assessment.escalation().selectedStep().ordinal(),
                false
        );
    }

    private static void renderLadder(
            Inventory inventory,
            List<PunishmentStep> steps,
            int selected,
            boolean frozenDraft
    ) {
        int shown = Math.min(
                steps.size(),
                steps.size() > MAX_LADDER_SLOTS ? MAX_LADDER_SLOTS - 1 : MAX_LADDER_SLOTS
        );
        for (int index = 0; index < shown; index++) {
            int slot = 18 + index;
            PunishmentStep step = steps.get(index);
            inventory.setItem(slot, ladderItem(step, index, selected, frozenDraft));
        }
        if (steps.size() > shown) {
            inventory.setItem(35, item(
                    Material.MAP,
                    "Additional Ladder Steps",
                    StaffMessageStyle.THEME_MUTED,
                    List.of(Component.text(
                            (steps.size() - shown) + " additional configured steps are not shown here.",
                            StaffMessageStyle.THEME_MUTED
                    ))
            ));
        }
    }

    private static ItemStack ladderItem(
            PunishmentStep step,
            int ordinal,
            int selected,
            boolean frozenDraft
    ) {
        LadderPosition position = ladderPosition(ordinal, selected);
        boolean permanent = step.sanctions().stream().anyMatch(spec -> spec.length().isPermanent());
        LadderVisual visual = ladderVisual(position, permanent);
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text(step.label(), StaffMessageStyle.THEME_CREAM));
        lore.add(Component.text(describe(step.sanctions()), sanctionTextColor(permanent)));
        lore.add(booleanLine("Permanent", permanent));
        lore.add(Component.text(ladderStatus(position, frozenDraft), visual.color()));
        return item(
                visual.material(),
                visual.prefix() + "Step " + (ordinal + 1),
                visual.color(),
                lore
        );
    }

    private static LadderPosition ladderPosition(int ordinal, int selected) {
        if (ordinal == selected) {
            return LadderPosition.CURRENT;
        }
        if (ordinal < selected) {
            return LadderPosition.PRIOR;
        }
        return LadderPosition.FUTURE;
    }

    private static LadderVisual ladderVisual(LadderPosition position, boolean permanent) {
        return switch (position) {
            case CURRENT -> new LadderVisual(
                    permanent ? Material.RED_CONCRETE : Material.LIME_CONCRETE,
                    StaffMessageStyle.THEME_GOLD,
                    "▶ "
            );
            case PRIOR -> new LadderVisual(Material.LIGHT_GRAY_CONCRETE, StaffMessageStyle.THEME_MUTED, "✓ ");
            case FUTURE -> permanent
                    ? new LadderVisual(Material.RED_CONCRETE, StaffMessageStyle.THEME_CRIMSON, "")
                    : new LadderVisual(Material.GRAY_CONCRETE, StaffMessageStyle.THEME_MUTED, "");
        };
    }

    private static TextColor sanctionTextColor(boolean permanent) {
        return permanent ? StaffMessageStyle.THEME_CRIMSON : StaffMessageStyle.THEME_MUTED;
    }

    private static String ladderStatus(LadderPosition position, boolean frozenDraft) {
        return switch (position) {
            case CURRENT -> frozenDraft ? "FROZEN DRAFT STEP" : "RECOMMENDED NOW";
            case PRIOR -> "Previous ladder step";
            case FUTURE -> "Future ladder step";
        };
    }

    private static ItemStack historyEntryItem(
            ModerationHistoryEntry entry,
            PunishmentGuiOverview overview,
            boolean sensitiveHistory
    ) {
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text(formatInstant(entry.occurredAt(), overview), StaffMessageStyle.THEME_MUTED));
        entry.punishmentType().ifPresent(type ->
                lore.add(Component.text("Type: " + humanize(type), StaffMessageStyle.THEME_MUTED)));
        lore.add(Component.text("Status: " + humanize(entry.status()), statusColor(entry.status())));
        if (!entry.publicReason().isBlank()) {
            lore.add(Component.text("Reason: " + compact(entry.publicReason(), MAX_HISTORY_REASON_LENGTH),
                    StaffMessageStyle.THEME_CREAM));
        }
        entry.caseId().ifPresent(caseId ->
                lore.add(Component.text("Case: " + caseId.value(), StaffMessageStyle.THEME_MUTED)));
        if (sensitiveHistory) {
            entry.actorName().ifPresent(name ->
                    lore.add(Component.text("Actor: " + name, StaffMessageStyle.THEME_MUTED)));
            entry.sensitiveReason().ifPresent(reason ->
                    lore.add(Component.text("Internal: " + compact(reason, 56), StaffMessageStyle.THEME_MUTED)));
        }
        return item(historyMaterial(entry), humanize(entry.eventType().name()), statusColor(entry.status()), lore);
    }

    private static Material historyMaterial(ModerationHistoryEntry entry) {
        if (entry.punishmentType().isPresent()) {
            String type = entry.punishmentType().orElseThrow().toUpperCase(Locale.ROOT);
            if (type.contains("BAN")) {
                return Material.BARRIER;
            }
            if (type.contains("MUTE")) {
                return Material.OAK_SIGN;
            }
            if (type.contains("WARNING")) {
                return Material.BELL;
            }
        }
        return switch (entry.eventType()) {
            case CASE_CREATED -> Material.BOOK;
            case SANCTION_REVOKED, SANCTION_OVERTURNED -> Material.REDSTONE;
            case SANCTION_EXPIRED, SANCTION_ENDED_EARLY -> Material.CLOCK;
            default -> Material.PAPER;
        };
    }

    private static void renderTargetPickerHeader(Inventory inventory, int page, int total) {
        inventory.setItem(0, item(
                Material.KNOWLEDGE_BOOK,
                "How to use /punish",
                StaffMessageStyle.THEME_COPPER,
                List.of(
                        Component.text("Choose a player to review reasons.", StaffMessageStyle.THEME_CREAM),
                        Component.text("Use /punish <player> for offline players.", StaffMessageStyle.THEME_MUTED),
                        Component.text("Nothing is applied until confirmation.", NamedTextColor.GREEN)
                )
        ));
        inventory.setItem(4, item(
                Material.COMPASS,
                "Select Player",
                StaffMessageStyle.THEME_COPPER,
                List.of(
                        Component.text(total + " visible online player" + (total == 1 ? "" : "s"), StaffMessageStyle.THEME_CREAM),
                        Component.text("Page " + (page + 1), StaffMessageStyle.THEME_MUTED),
                        Component.text("Click a player to choose a reason.", StaffMessageStyle.THEME_GOLD)
                )
        ));
    }

    private static void renderTargetEntries(Inventory inventory, List<Player> targets, int page) {
        int offset = page * CONTENT_SIZE;
        for (int index = 0; index < CONTENT_SIZE && offset + index < targets.size(); index++) {
            Player target = targets.get(offset + index);
            inventory.setItem(CONTENT_START + index, playerHead(
                    target.getUniqueId(),
                    target.getName(),
                    StaffMessageStyle.THEME_CREAM,
                    List.of(
                            booleanLine("Online", true),
                            Component.text("Click to open punishment categories.", StaffMessageStyle.THEME_GOLD)
                    )
            ));
        }
        if (targets.isEmpty()) {
            emptyState(inventory, "No visible online targets", "Use /punish <player> for an offline or historical player.");
        }
    }

    private static void renderTargetPickerFooter(Inventory inventory, int page, int total) {
        if (page > 0) {
            inventory.setItem(PREVIOUS_SLOT, button(Material.ARROW, "Previous Page", StaffMessageStyle.THEME_COPPER));
        }
        if ((page + 1) * CONTENT_SIZE < total) {
            inventory.setItem(NEXT_SLOT, button(Material.ARROW, "Next Page", StaffMessageStyle.THEME_COPPER));
        }
        inventory.setItem(48, pageLabel("Players", total, CONTENT_SIZE, page));
        inventory.setItem(TARGET_REFRESH_SLOT, button(Material.CLOCK, "Refresh Players", StaffMessageStyle.THEME_GOLD));
        inventory.setItem(TARGET_CLOSE_SLOT, button(Material.BARRIER, CLOSE_LABEL, StaffMessageStyle.THEME_CRIMSON));
    }

    private static ItemStack pageLabel(String section, long total, int pageSize, int page) {
        long count = Math.max(0, total);
        long pages = Math.max(1L, (count + pageSize - 1) / pageSize);
        return item(Material.MAP, section + " | " + (page + 1) + "/" + pages,
                StaffMessageStyle.THEME_MUTED, List.of(
                        Component.text(count + (count == 1 ? " entry" : " entries"), StaffMessageStyle.THEME_CREAM),
                        Component.text("Page indicator - not a button", StaffMessageStyle.THEME_MUTED)
                ));
    }

    private static void footerHistory(Inventory inventory) {
        inventory.setItem(HISTORY_SLOT, item(
                Material.BOOK,
                "History",
                StaffMessageStyle.THEME_COPPER,
                List.of(Component.text("Open this player's history.", StaffMessageStyle.THEME_GOLD))
        ));
    }

    private static void pageControls(Inventory inventory, int page, int entries) {
        if (page > 0) {
            inventory.setItem(PREVIOUS_SLOT, button(Material.ARROW, "Previous Page", StaffMessageStyle.THEME_COPPER));
        }
        if ((page + 1) * CONTENT_SIZE < entries) {
            inventory.setItem(NEXT_SLOT, button(Material.ARROW, "Next Page", StaffMessageStyle.THEME_COPPER));
        }
    }

    private static void emptyState(Inventory inventory, String title, String detail) {
        inventory.setItem(31, item(
                Material.GRAY_DYE,
                title,
                StaffMessageStyle.THEME_MUTED,
                List.of(Component.text(detail, StaffMessageStyle.THEME_MUTED))
        ));
    }

    /**
     * Quiet two-tone panel. Accent panes are visual separators, not controls.
     * Every screen uses this frame; action items are placed above it.
     */
    private static void fill(Inventory inventory) {
        ItemStack body = pane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack border = pane(Material.GRAY_STAINED_GLASS_PANE);
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            inventory.setItem(slot, slot < CONTENT_START || slot >= 45 ? border : body);
        }
        ItemStack accent = pane(Material.CYAN_STAINED_GLASS_PANE);
        inventory.setItem(1, accent);
        inventory.setItem(7, accent);
    }

    private static ItemStack pane(Material material) {
        return item(material, " ", StaffMessageStyle.THEME_MUTED, List.of());
    }

    private static Component title(PunishmentGuiState state) {
        String target = targetName(state.target());
        if (state instanceof PunishmentGuiState.Reasons reasons) {
            PunishmentGuiCategory category = PunishmentGuiCategory.byId(reasons.categoryId());
            return Component.text("Punish · " + (category == null ? "Reasons" : category.title()),
                    StaffMessageStyle.THEME_GOLD);
        }
        if (state instanceof PunishmentGuiState.Search) {
            return Component.text("Punish | Search", StaffMessageStyle.THEME_GOLD);
        }
        if (state instanceof PunishmentGuiState.Review) {
            return Component.text("Review · " + target, StaffMessageStyle.THEME_GOLD);
        }
        if (state instanceof PunishmentGuiState.History history) {
            return Component.text(
                    "History " + target + " · " + history.history().page() + "/" + Math.max(1, history.history().totalPages()),
                    StaffMessageStyle.THEME_GOLD
            );
        }
        return Component.text("Punish · " + target, StaffMessageStyle.THEME_GOLD);
    }

    private static Material reasonMaterial(ReasonPolicy policy) {
        if (policy.severity() >= EXTREME_SEVERITY_THRESHOLD) {
            return Material.ENCHANTED_BOOK;
        }
        if (policy.severity() >= HIGH_SEVERITY_THRESHOLD) {
            return Material.WRITABLE_BOOK;
        }
        if (policy.severity() >= MODERATE_SEVERITY_THRESHOLD) {
            return Material.BOOK;
        }
        return Material.PAPER;
    }

    private static TextColor reasonNameColor(ReasonPolicy policy) {
        if (policy.severity() >= EXTREME_SEVERITY_THRESHOLD) {
            return NamedTextColor.DARK_RED;
        }
        if (policy.severity() >= HIGH_SEVERITY_THRESHOLD) {
            return StaffMessageStyle.THEME_CRIMSON;
        }
        if (policy.severity() >= MODERATE_SEVERITY_THRESHOLD) {
            return StaffMessageStyle.THEME_GOLD;
        }
        return StaffMessageStyle.THEME_COPPER;
    }

    private static TextColor severityColor(int severity) {
        if (severity >= EXTREME_SEVERITY_THRESHOLD) {
            return NamedTextColor.DARK_RED;
        }
        if (severity >= HIGH_SEVERITY_THRESHOLD) {
            return StaffMessageStyle.THEME_CRIMSON;
        }
        if (severity >= MODERATE_SEVERITY_THRESHOLD) {
            return StaffMessageStyle.THEME_GOLD;
        }
        return StaffMessageStyle.THEME_COPPER;
    }

    private static String severityLabel(int severity) {
        if (severity >= EXTREME_SEVERITY_THRESHOLD) return "Severe";
        if (severity >= HIGH_SEVERITY_THRESHOLD) return "Serious";
        if (severity >= MODERATE_SEVERITY_THRESHOLD) return "Moderate";
        return "Mild";
    }

    private static ItemStack button(Material material, String name, TextColor color) {
        return item(material, name, color, List.of());
    }

    private static ItemStack playerHead(
            UUID playerId,
            String name,
            TextColor color,
            List<Component> lore
    ) {
        ItemStack item = ItemStack.of(Material.PLAYER_HEAD);
        ItemMeta rawMeta = item.getItemMeta();
        if (rawMeta instanceof SkullMeta meta) {
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(playerId));
            meta.displayName(displayName(name, color));
            meta.lore(cleanLore(lore));
            item.setItemMeta(meta);
            return item;
        }
        return item(Material.PLAYER_HEAD, name, color, lore);
    }

    private static ItemStack item(Material material, String name, TextColor color, List<Component> lore) {
        ItemStack item = ItemStack.of(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(displayName(name, color));
        meta.lore(cleanLore(lore));
        item.setItemMeta(meta);
        return item;
    }

    private static Component displayName(String name, TextColor color) {
        return Component.text(name, color)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true);
    }

    private static List<Component> cleanLore(List<Component> lore) {
        return lore.stream()
                .map(line -> line.decoration(TextDecoration.ITALIC, false))
                .toList();
    }

    private static Component booleanLine(String label, boolean value) {
        return Component.text(label + ": ", StaffMessageStyle.THEME_MUTED)
                .append(Component.text(value ? "YES" : "NO", value ? NamedTextColor.GREEN : StaffMessageStyle.THEME_CRIMSON));
    }

    private static Component yesNoLine(String label, boolean value) {
        return booleanLine(label, value);
    }

    private static Component activeSanctionLine(ActiveSanction sanction, PunishmentGuiOverview overview) {
        Component line = Component.text("• " + humanize(sanction.type().name()), StaffMessageStyle.THEME_CRIMSON);
        if (sanction.permanent()) {
            return line.append(Component.text(" · PERMANENT", StaffMessageStyle.THEME_CRIMSON));
        }
        return line.append(Component.text(
                " · expires " + formatInstant(sanction.expiresAt().orElseThrow(), overview),
                StaffMessageStyle.THEME_GOLD
        ));
    }

    private static TextColor statusColor(String status) {
        String normalized = status == null ? "" : status.toLowerCase(Locale.ROOT);
        if (containsStatusTerm(normalized, SUCCESS_STATUS_TERMS)) {
            return NamedTextColor.GREEN;
        }
        if (containsStatusTerm(normalized, FAILURE_STATUS_TERMS)) {
            return StaffMessageStyle.THEME_CRIMSON;
        }
        if (containsStatusTerm(normalized, FINISHED_STATUS_TERMS)) {
            return StaffMessageStyle.THEME_MUTED;
        }
        return StaffMessageStyle.THEME_GOLD;
    }

    private static boolean containsStatusTerm(String status, List<String> terms) {
        return terms.stream().anyMatch(status::contains);
    }

    static String describe(List<SanctionSpec> sanctions) {
        return sanctions.stream().map(PunishmentGuiRenderer::describe)
                .reduce((left, right) -> left + " + " + right)
                .orElse("No sanction");
    }

    private static String describe(SanctionSpec sanction) {
        SanctionLength length = sanction.length();
        if (length.isInstant()) {
            return humanize(sanction.type().name());
        }
        if (length.isPermanent()) {
            return "Permanent " + humanize(sanction.type().name());
        }
        return duration(length.temporary().orElseThrow()) + " " + humanize(sanction.type().name());
    }

    private static String duration(Duration duration) {
        if (duration.toDaysPart() > 0 && duration.toHoursPart() == 0
                && duration.toMinutesPart() == 0 && duration.toSecondsPart() == 0) {
            return duration.toDays() + "d";
        }
        if (duration.toHours() > 0 && duration.toMinutesPart() == 0 && duration.toSecondsPart() == 0) {
            return duration.toHours() + "h";
        }
        return duration.toString();
    }

    private static String targetName(PlayerIdentity target) {
        return PlayerNames.label(target);
    }

    private static String formatInstant(Instant instant, PunishmentGuiOverview overview) {
        return DATE.withZone(overview.timezone()).format(instant);
    }

    private static List<Component> wrapped(String value, int width, int maxLines, TextColor color) {
        String compact = value.replace('\n', ' ').replace('\r', ' ').trim();
        List<Component> lines = new ArrayList<>();
        for (int start = 0; start < compact.length() && lines.size() < maxLines; start += width) {
            lines.add(Component.text(compact.substring(start, Math.min(compact.length(), start + width)), color));
        }
        if (compact.length() > width * maxLines) {
            lines.add(Component.text("…", StaffMessageStyle.THEME_MUTED));
        }
        return List.copyOf(lines);
    }

    private static String compact(String value, int maxLength) {
        String normalized = value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
        if (normalized.length() <= maxLength) {
            return normalized;
        }
        return normalized.substring(0, Math.max(0, maxLength - 1)) + "…";
    }

    private static String humanize(String identifier) {
        String normalized = identifier == null ? "" : identifier.trim().toLowerCase(Locale.ROOT)
                .replace('_', ' ').replace('.', ' ').replace('-', ' ');
        if (normalized.isBlank()) {
            return "Unknown";
        }
        String[] words = normalized.split(" +");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            if (!result.isEmpty()) {
                result.append(' ');
            }
            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return result.toString();
    }

    private enum LadderPosition {
        CURRENT,
        PRIOR,
        FUTURE
    }

    private record LadderVisual(Material material, TextColor color, String prefix) {
    }

}
