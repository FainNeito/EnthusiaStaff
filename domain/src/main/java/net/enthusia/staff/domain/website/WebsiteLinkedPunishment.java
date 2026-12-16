package net.enthusia.staff.domain.website;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public record WebsiteLinkedPunishment(
        WebsiteAppealCandidate candidate,
        UUID minecraftUuid,
        boolean active,
        Optional<Instant> expiresAt,
        Optional<Instant> nextAppealAt
) {
    public WebsiteLinkedPunishment {
        if (candidate == null || minecraftUuid == null || expiresAt == null || nextAppealAt == null) {
            throw new IllegalArgumentException("Linked punishment fields are required");
        }
    }

    public boolean appealable() {
        return nextAppealAt.isEmpty();
    }
}
