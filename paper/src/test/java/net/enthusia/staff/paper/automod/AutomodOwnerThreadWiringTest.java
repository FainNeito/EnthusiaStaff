package net.enthusia.staff.paper.automod;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class AutomodOwnerThreadWiringTest {
    @Test
    void automodRoutesAlertsAndRepliesToRecipientOwnersAndQueuesOnlyThePlayerId() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/net/enthusia/staff/paper/automod/AutomodListener.java"));
        assertTrue(source.contains("StaffAlertOwnerDispatch.alert("));
        assertTrue(source.contains("messages.send(sender, StaffMessageStyle.style(Component.text(message)))"));
        assertTrue(source.contains("workers.execute(() -> createCase(playerId))"));
        assertFalse(source.contains("sender.sendMessage("));
        assertFalse(source.contains("createCase(player.getUniqueId())"));
    }
}
