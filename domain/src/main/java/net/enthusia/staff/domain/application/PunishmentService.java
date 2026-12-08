package net.enthusia.staff.domain.application;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.enthusia.staff.common.SecureIdentifiers;
import net.enthusia.staff.domain.OperationalMode;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.auth.ModerationAction;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.escalation.EscalationDecision;
import net.enthusia.staff.domain.escalation.EscalationEngine;
import net.enthusia.staff.domain.escalation.PunishmentStep;
import net.enthusia.staff.domain.escalation.ReasonPolicy;
import net.enthusia.staff.domain.ports.ModerationStore;
import net.enthusia.staff.domain.ports.ReasonPolicyRepository;
import net.enthusia.staff.domain.ports.SanctionLookup;
import net.enthusia.staff.domain.sanction.ActiveSanction;
import net.enthusia.staff.domain.sanction.SanctionSpec;
import net.enthusia.staff.domain.sanction.SanctionType;

public final class PunishmentService {
    private final Clock clock;
    private final SecureIdentifiers identifiers;
    private final AuthorizationPolicy authorization;
    private final ReasonPolicyRepository policies;
    private final ModerationStore store;
    private final SanctionLookup sanctionLookup;
    private final EscalationEngine escalation;
    private final List<Consumer<PunishmentPlan>> committedObservers = new CopyOnWriteArrayList<>();

    public PunishmentService(
            Clock clock,
            SecureIdentifiers identifiers,
            AuthorizationPolicy authorization,
            ReasonPolicyRepository policies,
            ModerationStore store,
            EscalationEngine escalation
    ) {
        this(clock, identifiers, authorization, policies, store, null, escalation);
    }

    public PunishmentService(
            Clock clock,
            SecureIdentifiers identifiers,
            AuthorizationPolicy authorization,
            ReasonPolicyRepository policies,
            ModerationStore store,
            SanctionLookup sanctionLookup,
            EscalationEngine escalation
    ) {
        this.clock = Objects.requireNonNull(clock);
        this.identifiers = Objects.requireNonNull(identifiers);
        this.authorization = Objects.requireNonNull(authorization);
        this.policies = Objects.requireNonNull(policies);
        this.store = Objects.requireNonNull(store);
        this.sanctionLookup = sanctionLookup;
        this.escalation = Objects.requireNonNull(escalation);
    }

    /**
     * Replaces all post-commit observers. Compatibility callers should prefer
     * {@link #addCommittedObserver(Consumer)} when multiple independent consumers may coexist.
     */
    public void setCommittedObserver(Consumer<PunishmentPlan> observer) {
        committedObservers.clear();
        committedObservers.add(Objects.requireNonNull(observer, "observer"));
    }

    /**
     * Adds a notification-only post-commit observer without displacing existing consumers.
     * The returned handle removes only this observer.
     */
    public Runnable addCommittedObserver(Consumer<PunishmentPlan> observer) {
        Consumer<PunishmentPlan> checked = Objects.requireNonNull(observer, "observer");
        committedObservers.add(checked);
        return () -> committedObservers.remove(checked);
    }

    public void clearCommittedObserver() {
        committedObservers.clear();
    }

    public List<ActiveSanction> activeSanctions(UUID playerId, Set<SanctionType> types, Instant now) {
        if (sanctionLookup == null) {
            throw new IllegalStateException("Authoritative sanction lookup is not attached to this service");
        }
        return sanctionLookup.activeFor(
                Objects.requireNonNull(playerId, "playerId"),
                Set.copyOf(Objects.requireNonNull(types, "types")),
                Objects.requireNonNull(now, "now")
        );
    }

    public PunishmentResult create(CreatePunishmentRequest request, OperationalMode mode) {
        return createConfirmed(request, mode, (PunishmentExpectation) null);
    }

    public PunishmentResult createConfirmed(
            CreatePunishmentRequest request,
            OperationalMode mode,
            PunishmentExpectation expectation
    ) {
        PunishmentEvaluation evaluation = evaluate(request, mode);
        if (evaluation instanceof PunishmentEvaluation.Rejected rejected) {
            return new PunishmentResult.Rejected(rejected.code(), rejected.message());
        }
        PunishmentAssessment assessment = ((PunishmentEvaluation.Allowed) evaluation).assessment();
        if (expectation != null && !expectation.matches(assessment)) {
            return recommendationChanged();
        }
        return createEvaluated(request, assessment);
    }

    /**
     * Compatibility overload for callers that have not yet adopted complete recommendation snapshots.
     */
    @Deprecated(forRemoval = false)
    public PunishmentResult createConfirmed(
            CreatePunishmentRequest request,
            OperationalMode mode,
            String expectedStepLabel
    ) {
        PunishmentEvaluation evaluation = evaluate(request, mode);
        if (evaluation instanceof PunishmentEvaluation.Rejected rejected) {
            return new PunishmentResult.Rejected(rejected.code(), rejected.message());
        }
        PunishmentAssessment assessment = ((PunishmentEvaluation.Allowed) evaluation).assessment();
        if (expectedStepLabel != null
                && !assessment.escalation().selectedStep().label().equals(expectedStepLabel)) {
            return recommendationChanged();
        }
        return createEvaluated(request, assessment);
    }

    private static PunishmentResult.Rejected recommendationChanged() {
        return new PunishmentResult.Rejected(
                "RECOMMENDATION_CHANGED",
                "The authoritative recommendation changed; review again before confirming"
        );
    }

    private PunishmentResult createEvaluated(
            CreatePunishmentRequest request,
            PunishmentAssessment assessment
    ) {
        ReasonPolicy policy = assessment.policy();
        PunishmentPlan plan = new PunishmentPlan(
                identifiers.newCaseId(),
                request.idempotencyKey(),
                request.targetId(),
                request.actor(),
                policy.id(),
                policy.family(),
                policy.publicReason(),
                request.internalExplanation(),
                assessment.configurationVersion(),
                request.visibility(),
                clock.instant(),
                assessment.escalation(),
                assessment.sanctions()
        );
        PunishmentResult result = store.createPunishment(plan);
        if (result instanceof PunishmentResult.Accepted) {
            notifyCommitted(plan);
        }
        return result;
    }

    private void notifyCommitted(PunishmentPlan plan) {
        for (Consumer<PunishmentPlan> observer : committedObservers) {
            try {
                observer.accept(plan);
            } catch (RuntimeException ignored) {
                // The punishment is already durable. Recovery consumers reconcile missed notifications.
            }
        }
    }

    public PunishmentEvaluation evaluate(CreatePunishmentRequest request, OperationalMode mode) {
        PunishmentEvaluation evaluation = evaluate(
                request,
                mode,
                ModerationAction.ISSUE_POLICY_SANCTION,
                true
        );
        if (!(evaluation instanceof PunishmentEvaluation.Allowed allowed)) {
            return evaluation;
        }
        if (requiresApproval(request.actor(), allowed.assessment())) {
            return new PunishmentEvaluation.Rejected(
                    "APPROVAL_REQUIRED",
                    "This punishment requires approval before it can be applied"
            );
        }
        return allowed;
    }

    PunishmentEvaluation evaluateRequestProposal(CreatePunishmentRequest request, OperationalMode mode) {
        Objects.requireNonNull(request);
        boolean enforceReasonRank = request.actor().rank() != StaffRank.DEVELOPER;
        return evaluate(
                request,
                mode,
                ModerationAction.REQUEST_POLICY_SANCTION,
                enforceReasonRank
        );
    }

    public boolean requiresApproval(Actor actor, PunishmentAssessment assessment) {
        Objects.requireNonNull(actor);
        Objects.requireNonNull(assessment);
        return PunishmentApprovalRules.requiresApproval(
                actor.rank(),
                assessment.sanctions(),
                PunishmentApprovalRules.isCustomDuration(assessment.policy(), assessment.sanctions())
        );
    }

    private PunishmentEvaluation evaluate(
            CreatePunishmentRequest request,
            OperationalMode mode,
            ModerationAction authority,
            boolean enforceReasonRank
    ) {
        Objects.requireNonNull(request);
        PunishmentEvaluation.Rejected accessIssue = accessIssue(request, mode, authority);
        if (accessIssue != null) {
            return accessIssue;
        }
        ReasonPolicyRepository.VersionedReasonPolicy resolved = policies.resolve(request.reasonId()).orElse(null);
        if (resolved == null) {
            return new PunishmentEvaluation.Rejected("UNKNOWN_REASON", "The configured reason does not exist");
        }
        PunishmentEvaluation.Rejected policyIssue = policyIssue(request, resolved.policy(), enforceReasonRank);
        if (policyIssue != null) {
            return policyIssue;
        }
        return assess(request, resolved);
    }

    private PunishmentEvaluation.Rejected accessIssue(
            CreatePunishmentRequest request,
            OperationalMode mode,
            ModerationAction authority
    ) {
        if (mode != OperationalMode.ACTIVE) {
            return new PunishmentEvaluation.Rejected("MODE_BLOCKED", "New punishments are disabled in " + mode);
        }
        if (!authorization.permits(request.actor(), authority)) {
            return new PunishmentEvaluation.Rejected("FORBIDDEN", "The actor is not permitted to perform this action");
        }
        return null;
    }

    private static PunishmentEvaluation.Rejected policyIssue(
            CreatePunishmentRequest request,
            ReasonPolicy policy,
            boolean enforceReasonRank
    ) {
        StaffRank actorRank = request.actor().rank();
        if (actorRank == StaffRank.SYSTEM && !policy.automaticDetectionAllowed()) {
            return new PunishmentEvaluation.Rejected(
                    "AUTOMATION_NOT_ALLOWED",
                    "The reason is not approved for automatic enforcement"
            );
        }
        if (enforceReasonRank && actorRank != StaffRank.SYSTEM
                && !meetsReasonRank(actorRank, policy.requiredRank())) {
            return new PunishmentEvaluation.Rejected(
                    "RANK_REQUIRED",
                    policy.requiredRank() + " is required for this reason"
            );
        }
        return null;
    }

    private PunishmentEvaluation assess(
            CreatePunishmentRequest request,
            ReasonPolicyRepository.VersionedReasonPolicy resolved
    ) {
        ReasonPolicy policy = resolved.policy();
        EscalationDecision decision = escalation.decide(
                policy,
                store.relatedHistory(request.targetId(), policy.family()),
                clock.instant()
        );
        List<SanctionSpec> sanctions = selectedSanctions(request, policy, decision);
        if (sanctions == null) {
            return new PunishmentEvaluation.Rejected(
                    "FORBIDDEN_OVERRIDE",
                    "The requested override exceeds the actor's authority"
            );
        }
        return new PunishmentEvaluation.Allowed(new PunishmentAssessment(
                resolved.version(), policy, decision, sanctions
        ));
    }

    private static boolean meetsReasonRank(StaffRank actorRank, StaffRank requiredRank) {
        if (actorRank == StaffRank.HELPER && requiredRank == StaffRank.MOD) {
            return true;
        }
        return actorRank.atLeast(requiredRank);
    }

    private List<SanctionSpec> selectedSanctions(
            CreatePunishmentRequest request,
            ReasonPolicy policy,
            EscalationDecision decision
    ) {
        if (!request.usesOverride()) {
            return decision.selectedStep().sanctions();
        }

        List<SanctionSpec> requested = request.overrideSanctions();
        List<PunishmentStep> exactSteps = policy.steps().stream()
                .filter(step -> step.sanctions().equals(requested))
                .toList();
        if (!exactSteps.isEmpty()) {
            int selectedOrdinal = decision.selectedStep().ordinal();
            if (exactSteps.stream().anyMatch(step -> step.ordinal() == selectedOrdinal)) {
                return requested;
            }
            ModerationAction action = exactSteps.stream().anyMatch(step -> step.ordinal() < selectedOrdinal)
                    ? ModerationAction.LOWER_RECOMMENDATION
                    : ModerationAction.RAISE_RECOMMENDATION;
            return authorization.permits(request.actor(), action) ? requested : null;
        }

        boolean configuredTypes = policy.steps().stream()
                .map(PunishmentStep::sanctions)
                .anyMatch(configured -> sameTypeShape(configured, requested));
        if (configuredTypes) {
            boolean allowed = authorization.permits(request.actor(), ModerationAction.USE_CUSTOM_DURATION)
                    || authorization.permits(request.actor(), ModerationAction.REQUEST_CUSTOM_DURATION);
            return allowed ? requested : null;
        }
        return authorization.permits(request.actor(), ModerationAction.USE_CUSTOM_COMBINATION)
                ? requested
                : null;
    }

    private static boolean sameTypeShape(List<SanctionSpec> left, List<SanctionSpec> right) {
        return typeCounts(left).equals(typeCounts(right));
    }

    private static Map<SanctionType, Integer> typeCounts(List<SanctionSpec> sanctions) {
        Map<SanctionType, Integer> counts = new EnumMap<>(SanctionType.class);
        sanctions.forEach(spec -> counts.merge(spec.type(), 1, Integer::sum));
        return counts;
    }
}
