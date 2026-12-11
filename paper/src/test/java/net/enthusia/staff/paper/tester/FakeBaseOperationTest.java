package net.enthusia.staff.paper.tester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FakeBaseOperationTest {
    private static final Instant START = Instant.parse("2026-08-07T20:00:00Z");

    @Test
    void warningFiresOncePerExpiryWindowAndExtendResetsIt() {
        FakeBaseOperation operation = operation();

        assertFalse(operation.markWarningIfDue(START.plusSeconds(239), Duration.ofMinutes(1)));
        assertTrue(operation.markWarningIfDue(START.plusSeconds(240), Duration.ofMinutes(1)));
        assertFalse(operation.markWarningIfDue(START.plusSeconds(250), Duration.ofMinutes(1)));

        assertTrue(operation.extend(START.plusSeconds(250), Duration.ofMinutes(5)));
        assertEquals(300L, operation.remainingSeconds(START.plusSeconds(250)));
        assertFalse(operation.markWarningIfDue(START.plusSeconds(489), Duration.ofMinutes(1)));
        assertTrue(operation.markWarningIfDue(START.plusSeconds(490), Duration.ofMinutes(1)));
    }

    @Test
    void expiredOperationCannotBeExtendedBeforeLifecycleCleanupRuns() {
        FakeBaseOperation operation = operation();

        assertFalse(operation.extend(START.plusSeconds(300), Duration.ofMinutes(5)));
        assertFalse(operation.extend(START.plusSeconds(301), Duration.ofMinutes(5)));
        assertEquals(0L, operation.remainingSeconds(START.plusSeconds(301)));
    }

    @Test
    void closeAndViewerCleanupStateAreIdempotent() {
        FakeBaseOperation operation = operation();
        UUID viewer = UUID.randomUUID();

        assertTrue(operation.addViewerIfOpen(viewer));
        assertTrue(operation.viewersSnapshot().contains(viewer));
        operation.removeViewer(viewer);
        assertFalse(operation.viewersSnapshot().contains(viewer));
        assertTrue(operation.close());
        assertFalse(operation.close());
        assertFalse(operation.addViewerIfOpen(UUID.randomUUID()));
        assertFalse(operation.extend(START.plusSeconds(10), Duration.ofMinutes(5)));
        assertFalse(operation.markWarningIfDue(START.plusSeconds(240), Duration.ofMinutes(1)));
    }

    @Test
    void renderedViewerIsRejectedIfCloseWonAfterAdmission() {
        FakeBaseOperation operation = operation();
        UUID viewer = UUID.randomUUID();

        assertTrue(operation.addViewerIfOpen(viewer));
        assertTrue(operation.close());
        assertFalse(operation.retainViewerAfterRender(viewer));
        assertFalse(operation.viewersSnapshot().contains(viewer));
    }

    @Test
    void renderedViewerRemainsTrackedWhileOperationIsOpen() {
        FakeBaseOperation operation = operation();
        UUID viewer = UUID.randomUUID();

        assertTrue(operation.addViewerIfOpen(viewer));
        assertTrue(operation.retainViewerAfterRender(viewer));
        assertTrue(operation.viewersSnapshot().contains(viewer));
    }

    @Test
    void expiryIsInclusiveAtDeadline() {
        FakeBaseOperation operation = operation();
        assertFalse(operation.expired(START.plusSeconds(299)));
        assertTrue(operation.expired(START.plusSeconds(300)));
        assertEquals(0L, operation.remainingSeconds(START.plusSeconds(300)));
    }

    @Test
    void reactionRequiresARenderedLiveProbeAndOnlyAnnouncesOnceAcrossExtensions() {
        FakeBaseOperation operation = operation();
        assertFalse(operation.displayed());
        assertFalse(operation.markReaction(START));
        operation.markDisplayed();
        assertTrue(operation.displayed());
        assertTrue(operation.markReaction(START.plusSeconds(1)));
        assertTrue(operation.reacted());
        assertTrue(operation.extend(START.plusSeconds(2), Duration.ofMinutes(5)));
        assertFalse(operation.markReaction(START.plusSeconds(3)));

        FakeBaseOperation expired = operation();
        expired.markDisplayed();
        assertFalse(expired.markReaction(START.plusSeconds(300)));
        assertTrue(expired.close());
        assertFalse(expired.displayed());
        assertFalse(expired.markReaction(START.plusSeconds(4)));
    }

    @Test
    void baseEntryTracksTheFootprintAndOnlyModerationRanksReceiveFeedback() {
        FakeBaseOperation operation = operation();
        var outside = new org.bukkit.Location(null, 4.5, 64, 8.5);
        var inside = new org.bukkit.Location(null, 5.5, 64, 8.5);
        assertTrue(operation.bounds.entered(outside, inside));
        assertFalse(operation.bounds.entered(inside, inside));
        assertFalse(operation.bounds.entered(outside, new org.bukkit.Location(null, 5.5, 63, 8.5)));
        assertFalse(operation.occupies(5, 64, 8));
        assertTrue(operation.occupies(5, 65, 8));
        for (var rank : net.enthusia.staff.domain.auth.StaffRank.values()) {
            assertEquals(rank.canApprovePunishmentRequests(), FakeProbeStaffFeedback.receivesAlerts(rank));
        }
    }

    private static FakeBaseOperation operation() {
        return new FakeBaseOperation(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                new FakeBasePlacementPlanner.Anchor(8, 64, 8),
                START,
                Duration.ofMinutes(5),
                FakeBaseTemplate.standard(),
                "Target"
        );
    }
}
