package net.enthusia.staff.domain.sanction;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.UUID;
import net.enthusia.staff.common.IdempotencyKey;
import net.enthusia.staff.domain.auth.Actor;
import net.enthusia.staff.domain.auth.StaffRank;
import org.junit.jupiter.api.Test;

class ImportedBanRecoveryRequestTest {
    private static final Actor FOUNDER = new Actor(UUID.randomUUID(), "Founder", StaffRank.FOUNDER);

    @Test
    void onlyADedicatedFounderEndCanRequestRecovery() {
        assertTrue(request(FOUNDER, SanctionChangeAction.END_EARLY, false, Optional.empty()).importedBanRecovery());
        for (StaffRank rank : StaffRank.values()) {
            if (rank != StaffRank.FOUNDER) {
                Actor other = new Actor(UUID.randomUUID(), "Other", rank);
                assertThrows(IllegalArgumentException.class,
                        () -> request(other, SanctionChangeAction.END_EARLY, false, Optional.empty()));
            }
        }
        assertThrows(IllegalArgumentException.class, () -> request(
                new Actor(new UUID(0, 0), "Console", StaffRank.FOUNDER),
                SanctionChangeAction.END_EARLY, false, Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> request(FOUNDER, SanctionChangeAction.REVOKE, false, Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> request(FOUNDER, SanctionChangeAction.END_EARLY, true, Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> request(FOUNDER, SanctionChangeAction.END_EARLY, false, Optional.of(UUID.randomUUID())));
    }

    @Test
    void ordinaryEndDoesNotOptInAndCannotUseTheReservedAuditOrigin() {
        assertFalse(new ExactSanctionChangeRequest(
                new IdempotencyKey("ordinary"), UUID.randomUUID(), 0, FOUNDER, SanctionChangeAction.END_EARLY,
                Optional.empty(), "Reviewed the original reason", Optional.empty(), Optional.empty(), "paper", true
        ).importedBanRecovery());
        assertThrows(IllegalArgumentException.class, () -> new ExactSanctionChangeRequest(
                new IdempotencyKey("ordinary"), UUID.randomUUID(), 0, FOUNDER, SanctionChangeAction.END_EARLY,
                Optional.empty(), "Reviewed the original reason", Optional.empty(), Optional.empty(),
                ExactSanctionChangeRequest.RECOVERY_ORIGIN, false
        ));
    }

    private static ExactSanctionChangeRequest request(
            Actor actor, SanctionChangeAction action, boolean bypass, Optional<UUID> linkedRequest
    ) {
        return new ExactSanctionChangeRequest(
                new IdempotencyKey("litebans-recovery:test"), UUID.randomUUID(), 0, actor, action,
                Optional.empty(), "Reviewed the original reason", Optional.empty(), linkedRequest,
                ExactSanctionChangeRequest.RECOVERY_ORIGIN, bypass, true
        );
    }
}
