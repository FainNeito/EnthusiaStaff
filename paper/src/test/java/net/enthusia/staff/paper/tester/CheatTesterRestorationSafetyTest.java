package net.enthusia.staff.paper.tester;

import static org.junit.jupiter.api.Assertions.assertEquals;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CheatTesterRestorationSafetyTest {
    private static final String FAILURE_VALUE = "failure";
    private static final String CHECKPOINT_STEP = "checkpoint";
    private static final String RESTORE_STEP = "restore";
    @Test
    void failedEvidenceCaptureStillAllowsRestoration() {
        List<String> calls = new ArrayList<>();
        String captured = CheatTesterManager.captureForRestoration(() -> {
            throw new IllegalStateException("target metadata unavailable");
        }, failure -> calls.add("capture-failed"));
        CheatTesterManager.checkpointThenRestore(() -> calls.add("checkpoint:" + captured),
                () -> calls.add(RESTORE_STEP), failure -> calls.add("failed"));
        assertEquals(List.of("capture-failed", "checkpoint:{\"evidenceCaptureFailed\":true}", RESTORE_STEP), calls);
    }

    @Test
    void failedStoreSupplierOrCheckpointStillSchedulesExactlyOneRestoration() {
        List<String> calls = new ArrayList<>();
        CheatTesterManager.checkpointThenRestore(() -> {
            calls.add(CHECKPOINT_STEP);
            throw new IllegalStateException("storage unavailable");
        }, () -> calls.add(RESTORE_STEP), failure -> calls.add(FAILURE_VALUE));
        assertEquals(List.of(CHECKPOINT_STEP, FAILURE_VALUE, RESTORE_STEP), calls);
    }

    @Test
    void successfulCaptureAndCheckpointPreserveEvidenceAndOrder() {
        List<String> calls = new ArrayList<>();
        assertEquals("evidence", CheatTesterManager.captureForRestoration(() -> "evidence", failure -> calls.add(FAILURE_VALUE)));
        CheatTesterManager.checkpointThenRestore(() -> calls.add(CHECKPOINT_STEP), () -> calls.add(RESTORE_STEP), failure -> calls.add(FAILURE_VALUE));
        assertEquals(List.of(CHECKPOINT_STEP, RESTORE_STEP), calls);
    }
}
