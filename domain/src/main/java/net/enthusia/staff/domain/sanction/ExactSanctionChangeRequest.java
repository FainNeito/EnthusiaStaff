package net.enthusia.staff.domain.sanction;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import net.enthusia.staff.common.Checks;
import net.enthusia.staff.common.IdempotencyKey;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.StaffRank;

public record ExactSanctionChangeRequest(
        IdempotencyKey idempotencyKey,
        UUID sanctionId,
        long expectedRevision,
        Actor actor,
        SanctionChangeAction action,
        Optional<Instant> replacementExpiration,
        String reason,
        Optional<UUID> linkedAppealId,
        Optional<UUID> linkedPunishmentRequestId,
        String originRuntime,
        boolean bypassHierarchy,
        boolean importedBanRecovery
) {
    public static final String RECOVERY_ORIGIN = "paper-litebans-recovery";

    public ExactSanctionChangeRequest(
            IdempotencyKey idempotencyKey, UUID sanctionId, long expectedRevision, Actor actor,
            SanctionChangeAction action, Optional<Instant> replacementExpiration, String reason,
            Optional<UUID> linkedAppealId, Optional<UUID> linkedPunishmentRequestId,
            String originRuntime, boolean bypassHierarchy
    ) {
        this(idempotencyKey, sanctionId, expectedRevision, actor, action, replacementExpiration, reason,
                linkedAppealId, linkedPunishmentRequestId, originRuntime, bypassHierarchy, false);
    }

    public ExactSanctionChangeRequest {
        if (idempotencyKey == null || sanctionId == null || expectedRevision < 0 || actor == null || action == null
                || replacementExpiration == null || linkedAppealId == null
                || linkedPunishmentRequestId == null) {
            throw new IllegalArgumentException("exact sanction change fields must be present");
        }
        if (action != SanctionChangeAction.REDUCE_DURATION
                && action != SanctionChangeAction.END_EARLY
                && action != SanctionChangeAction.REVOKE
                && action != SanctionChangeAction.FULL_OVERTURN) {
            throw new IllegalArgumentException("action is not supported for an exact sanction change");
        }
        boolean needsExpiration = action == SanctionChangeAction.REDUCE_DURATION;
        if (needsExpiration != replacementExpiration.isPresent()) {
            throw new IllegalArgumentException("replacement expiration presence does not match the action");
        }
        if (linkedAppealId.isPresent() && action != SanctionChangeAction.FULL_OVERTURN) {
            throw new IllegalArgumentException("appeal linkage is only valid for overturns");
        }
        if (bypassHierarchy && !mayRequestHierarchyBypass(actor.rank(), linkedAppealId)) {
            throw new IllegalArgumentException("hierarchy bypass requires Founder authority or an appeal reviewer link");
        }
        if (importedBanRecovery && (actor.rank() != StaffRank.FOUNDER
                || actor.id().equals(new UUID(0L, 0L)) || actor.id().equals(new UUID(0L, 1L))
                || action != SanctionChangeAction.END_EARLY || bypassHierarchy
                || linkedAppealId.isPresent() || linkedPunishmentRequestId.isPresent()
                || !RECOVERY_ORIGIN.equals(originRuntime)
                || !idempotencyKey.value().startsWith("litebans-recovery:"))) {
            throw new IllegalArgumentException("Imported ban recovery requires a dedicated Founder end action");
        }
        if (!importedBanRecovery && (RECOVERY_ORIGIN.equals(originRuntime)
                || idempotencyKey.value().startsWith("litebans-recovery:"))) {
            throw new IllegalArgumentException("Imported ban recovery origin is reserved");
        }
        reason = Checks.nonBlank(reason, "reason", 2_000);
        originRuntime = Checks.nonBlank(originRuntime, "originRuntime", 64);
    }

    private static boolean mayRequestHierarchyBypass(
            StaffRank actorRank,
            Optional<UUID> linkedAppealId
    ) {
        if (actorRank == StaffRank.FOUNDER) {
            return true;
        }
        return linkedAppealId.isPresent()
                && (actorRank == StaffRank.MOD || actorRank == StaffRank.ADMIN);
    }
}
