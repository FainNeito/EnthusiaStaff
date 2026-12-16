package net.enthusia.staff.velocity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.Headers;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.AuthorizationPolicy;
import net.enthusia.staff.domain.auth.ModerationAction;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.moderation.DiscordUserId;
import net.enthusia.staff.domain.ports.WebsiteModerationStore;
import net.enthusia.staff.domain.website.LinkedAppealScope;
import net.enthusia.staff.domain.website.WebsiteAppealDecisionPreparation;
import net.enthusia.staff.domain.website.WebsiteAppealMutation;
import net.enthusia.staff.domain.website.WebsiteAppealPage;
import net.enthusia.staff.domain.website.WebsiteAppealSubmission;
import net.enthusia.staff.domain.website.WebsiteLinkedPunishment;
import net.enthusia.staff.domain.website.WebsiteLinkedPunishmentPage;

final class WebsiteAppealWorkflowEndpoint {
    private static final int MIN_APPEAL_REASON_LENGTH = 10;
    private static final int MAX_APPEAL_REASON_LENGTH = 1_000;
    private static final int MIN_DECISION_NOTE_LENGTH = 3;
    private static final int MAX_DECISION_NOTE_LENGTH = 1_000;
    private static final String EXPECTED_VERSION = "expectedVersion";
    private static final String IDEMPOTENCY_KEY = "idempotencyKey";
    private static final Set<String> REVIEWER_STATES = Set.of(
            "ALL",
            "OPEN",
            "INFORMATION_REQUESTED",
            "APPROVAL_PENDING",
            "APPLIED",
            "DENIED",
            "REJECTED"
    );

    private final WebsiteModerationStore store;
    private final AuthorizationPolicy authorization;
    private final Clock clock;
    private final WebsiteApiRequestDecoder decoder;
    private final WebsiteAppealEndpoint acceptance;
    private final WebsiteReviewerAuthority reviewerAuthority;
    private final ObjectMapper json = new ObjectMapper();

    WebsiteAppealWorkflowEndpoint(
            WebsiteModerationStore store,
            AuthorizationPolicy authorization,
            Clock clock,
            WebsiteApiRequestDecoder decoder,
            WebsiteAppealEndpoint acceptance,
            WebsiteReviewerAuthority reviewerAuthority
    ) {
        if (store == null || authorization == null || clock == null
                || decoder == null || acceptance == null || reviewerAuthority == null) {
            throw new IllegalArgumentException("Website appeal workflow dependencies are required");
        }
        this.store = store;
        this.authorization = authorization;
        this.clock = clock;
        this.decoder = decoder;
        this.acceptance = acceptance;
        this.reviewerAuthority = reviewerAuthority;
    }

    Object eligible(ObjectNode input) {
        String accountId = decoder.uuidText(input, "accountId");
        return Map.of(
                "punishments",
                store.eligibleAppeals(accountId, 100, clock.instant())
                        .stream()
                        .map(WebsiteApiResponses::appealCandidate)
                        .toList()
        );
    }

    Object mine(ObjectNode input) {
        String accountId = decoder.uuidText(input, "accountId");
        return Map.of(
                "appeals",
                store.playerAppeals(accountId, 100, clock.instant())
                        .stream()
                        .map(WebsiteApiResponses::appeal)
                        .toList()
        );
    }

    Object submit(ObjectNode input) {
        UUID punishmentId = decoder.uuid(input, "punishmentId");
        String accountId = decoder.uuidText(input, "accountId");
        String username = decoder.minecraftUsername(input, "username");
        String reason = appealReason(input);
        String idempotencyKey = decoder.text(input, IDEMPOTENCY_KEY, 128);
        WebsiteAppealSubmission submission = store.submitAppeal(
                punishmentId,
                accountId,
                username,
                reason,
                idempotencyKey,
                clock.instant()
        );
        Map<String, Object> response = new LinkedHashMap<>(
                WebsiteApiResponses.appeal(submission.appeal())
        );
        response.put("replayed", submission.replayed());
        return response;
    }

    Object linked(ObjectNode input) {
        DiscordUserId discordUserId = discordUserId(input);
        LinkedAppealScope scope;
        try {
            scope = LinkedAppealScope.valueOf(decoder.text(input, "scope", 7));
        } catch (IllegalArgumentException exception) {
            throw badRequest("INVALID_APPEAL_SCOPE", "The punishment scope is invalid");
        }
        Optional<UUID> minecraftUuid = input.has("minecraftUuid") && !input.get("minecraftUuid").isNull()
                ? Optional.of(decoder.uuid(input, "minecraftUuid")) : Optional.empty();
        WebsiteLinkedPunishmentPage page = store.linkedPunishments(
                discordUserId, scope, minecraftUuid,
                Optional.ofNullable(optionalText(input, "cursor", 256)), 100, clock.instant()
        );
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("punishments", page.items().stream().map(WebsiteAppealWorkflowEndpoint::linkedPunishment).toList());
        response.put("nextCursor", page.nextCursor().orElse(null));
        return response;
    }

    Object submitLinked(ObjectNode input) {
        WebsiteAppealSubmission submission = store.submitLinkedAppeal(
                decoder.uuid(input, "punishmentId"),
                decoder.uuidText(input, "accountId"),
                discordUserId(input),
                decoder.uuid(input, "minecraftUuid"),
                appealReason(input),
                decoder.text(input, IDEMPOTENCY_KEY, 128),
                clock.instant()
        );
        Map<String, Object> response = new LinkedHashMap<>(WebsiteApiResponses.appeal(submission.appeal()));
        response.put("replayed", submission.replayed());
        return response;
    }

    private DiscordUserId discordUserId(ObjectNode input) {
        String value = decoder.text(input, "discordUserId", 20);
        if (!value.matches("[1-9][0-9]{15,19}")) {
            throw badRequest("INVALID_DISCORD_ID", "Discord identity is invalid");
        }
        try {
            return new DiscordUserId(value);
        } catch (IllegalArgumentException exception) {
            throw badRequest("INVALID_DISCORD_ID", "Discord identity is invalid");
        }
    }

    private static Map<String, Object> linkedPunishment(WebsiteLinkedPunishment punishment) {
        Map<String, Object> response = new LinkedHashMap<>(WebsiteApiResponses.appealCandidate(punishment.candidate()));
        response.put("minecraftUuid", punishment.minecraftUuid().toString());
        response.put("active", punishment.active());
        response.put("appealable", punishment.appealable());
        response.put("expiresAt", punishment.expiresAt().map(Instant::toString).orElse(null));
        response.put("nextAppealAt", punishment.nextAppealAt().map(Instant::toString).orElse(null));
        return response;
    }

    Object edit(UUID appealId, ObjectNode input) {
        String accountId = decoder.uuidText(input, "accountId");
        int expectedVersion = decoder.integer(input, EXPECTED_VERSION, 1, Integer.MAX_VALUE);
        WebsiteAppealMutation mutation = store.editAppeal(
                appealId,
                expectedVersion,
                accountId,
                appealReason(input),
                decoder.text(input, IDEMPOTENCY_KEY, 128),
                clock.instant()
        );
        return mutationResponse(mutation);
    }

    Object claim(UUID appealId, ObjectNode input) {
        Actor reviewer = reviewer(input);
        requireReviewAccess(reviewer);
        WebsiteAppealMutation mutation = store.claimAppeal(
                appealId,
                decoder.integer(input, EXPECTED_VERSION, 1, Integer.MAX_VALUE),
                reviewer.id(),
                reviewer.rank().name(),
                decoder.text(input, IDEMPOTENCY_KEY, 128),
                clock.instant()
        );
        return mutationResponse(mutation);
    }

    Object reopen(UUID appealId, ObjectNode input) {
        Actor reviewer = reviewer(input);
        requireReopenAccess(reviewer);
        String note = decoder.text(input, "note", MAX_DECISION_NOTE_LENGTH).trim();
        if (note.length() < MIN_DECISION_NOTE_LENGTH) {
            throw badRequest("INVALID_REOPEN_NOTE", "The appeal reopen note is too short");
        }
        WebsiteAppealMutation mutation = store.reopenAppeal(
                appealId,
                decoder.integer(input, EXPECTED_VERSION, 1, Integer.MAX_VALUE),
                reviewer.id(),
                reviewer.rank().name(),
                note,
                decoder.text(input, IDEMPOTENCY_KEY, 128),
                clock.instant()
        );
        return mutationResponse(mutation);
    }

    Object list(ObjectNode input) {
        Actor reviewer = reviewer(input);
        requireReviewAccess(reviewer);
        String state = decoder.text(input, "status", 32).toUpperCase(java.util.Locale.ROOT);
        if (!REVIEWER_STATES.contains(state)) {
            throw badRequest("INVALID_APPEAL_STATE", "The appeal state filter is invalid");
        }
        String cursor = optionalText(input, "cursor", 128);
        int limit = decoder.integer(input, "limit", 1, 100);
        WebsiteAppealPage page = store.listAppeals(
                state,
                Optional.ofNullable(cursor),
                limit,
                clock.instant()
        );
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("appeals", page.items().stream().map(WebsiteApiResponses::appeal).toList());
        response.put("nextCursor", page.nextCursor().orElse(null));
        return response;
    }

    Object decide(UUID appealId, ObjectNode input) {
        Actor reviewer = reviewer(input);
        requireReviewAccess(reviewer);
        String decision = decoder.text(input, "decision", 32);
        int expectedVersion = decoder.integer(input, EXPECTED_VERSION, 1, Integer.MAX_VALUE);
        String note = decoder.text(input, "note", MAX_DECISION_NOTE_LENGTH).trim();
        if (note.length() < MIN_DECISION_NOTE_LENGTH) {
            throw badRequest("INVALID_DECISION_NOTE", "The appeal decision note is too short");
        }
        String idempotencyKey = decoder.text(input, IDEMPOTENCY_KEY, 128);
        WebsiteAppealDecisionPreparation preparation = store.prepareAppealDecision(
                appealId,
                expectedVersion,
                decision,
                note,
                reviewer.id(),
                reviewer.rank().name(),
                idempotencyKey,
                clock.instant()
        );
        if (preparation.requiresAcceptance()) {
            return accept(preparation, reviewer, note);
        }
        Map<String, Object> response = new LinkedHashMap<>(
                WebsiteApiResponses.appeal(preparation.appeal())
        );
        response.put("replayed", preparation.replayed());
        return response;
    }

    private Object accept(
            WebsiteAppealDecisionPreparation preparation,
            Actor reviewer,
            String reason
    ) {
        ObjectNode input = json.createObjectNode();
        input.put("appealId", preparation.appeal().appealId().toString());
        input.put("punishmentId", preparation.appeal().punishmentId().toString());
        input.put("caseId", preparation.appeal().caseId().value());
        input.put("playerAccountId", preparation.playerAccountId());
        input.put("actorAccountId", reviewer.id().toString());
        input.put("actorRank", reviewer.rank().name());
        input.put("reason", reason);
        Headers headers = new Headers();
        headers.add(
                "idempotency-key",
                "workflow:" + preparation.appeal().appealId()
        );
        return acceptance.accept(headers, input);
    }

    private String appealReason(ObjectNode input) {
        String reason = decoder.text(input, "reason", MAX_APPEAL_REASON_LENGTH).trim();
        if (reason.length() < MIN_APPEAL_REASON_LENGTH) {
            throw badRequest("INVALID_REASON", "The appeal reason is too short");
        }
        return reason;
    }

    private Actor reviewer(ObjectNode input) {
        UUID actorAccountId = decoder.uuid(input, "actorAccountId");
        String actorRank = decoder.text(input, "actorRank", 16);
        return reviewerAuthority.resolve(actorAccountId, actorRank);
    }

    private void requireReviewAccess(Actor reviewer) {
        if (!authorization.permits(reviewer, ModerationAction.ACCEPT_APPEAL)) {
            throw new WebsiteApiException(
                    403,
                    "APPEAL_REVIEW_FORBIDDEN",
                    "The website reviewer is not authorized to review appeals"
            );
        }
    }

    private static void requireReopenAccess(Actor reviewer) {
        if (reviewer.rank() != StaffRank.ADMIN && reviewer.rank() != StaffRank.FOUNDER) {
            throw new WebsiteApiException(
                    403,
                    "APPEAL_REOPEN_FORBIDDEN",
                    "Only Admin or Founder reviewers may reopen appeals"
            );
        }
    }

    private static Map<String, Object> mutationResponse(WebsiteAppealMutation mutation) {
        Map<String, Object> response = new LinkedHashMap<>(WebsiteApiResponses.appeal(mutation.appeal()));
        response.put("replayed", mutation.replayed());
        response.put("claimed", mutation.claimed());
        return response;
    }

    private static String optionalText(ObjectNode input, String field, int maximumLength) {
        if (!input.has(field) || input.get(field).isNull()) {
            return null;
        }
        if (!input.get(field).isTextual() || input.get(field).textValue().isBlank()
                || input.get(field).textValue().length() > maximumLength) {
            throw badRequest("INVALID_APPEAL_CURSOR", "The appeal cursor is invalid");
        }
        return input.get(field).textValue();
    }

    private static WebsiteApiException badRequest(String code, String message) {
        return new WebsiteApiException(400, code, message);
    }
}
