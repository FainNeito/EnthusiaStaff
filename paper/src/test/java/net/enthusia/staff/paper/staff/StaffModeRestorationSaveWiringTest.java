package net.enthusia.staff.paper.staff;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class StaffModeRestorationSaveWiringTest {
    private static final Path SOURCE = Path.of(
            "src/main/java/net/enthusia/staff/paper/staff/StaffModeManager.java");

    @Test
    void restoredPlayerIsSavedBeforeTheDurableSessionCanClose() throws IOException {
        String source = Files.readString(SOURCE).replace("\r\n", "\n");
        int start = source.indexOf("private void restoreAndVerify(UUID playerId, StaffSessionSnapshot session,\n");
        int end = source.indexOf("private boolean restoreSavedState", start);
        assertTrue(start >= 0 && end > start, "Could not locate restoreAndVerify");
        String method = source.substring(start, end);

        int restored = method.indexOf("codec.verifiedRestorationChecksum(");
        int saved = method.indexOf("player.saveData();");
        int closing = method.indexOf("completeRestoration(");

        assertTrue(restored >= 0 && restored < saved, "Only a verified restoration may be saved");
        assertTrue(saved < closing, "The restored player must be saved before the session is closed");
    }
}
