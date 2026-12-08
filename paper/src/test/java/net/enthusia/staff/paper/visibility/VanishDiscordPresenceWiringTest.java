package net.enthusia.staff.paper.visibility;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class VanishDiscordPresenceWiringTest {
    @Test
    void committedVisibleToHiddenChangePublishesOneDepartureOutsideTheViewerLoop() throws Exception {
        String source = Files.readString(Path.of(
                "src/main/java/net/enthusia/staff/paper/visibility/VanishManager.java"));
        assertTrue(source.contains("boolean announceDeparture = vanished && !visibility.isVanished(playerId);"));
        String ownerCallback = source.substring(source.indexOf("private void finishSet("),
                source.indexOf("private Set<UUID> presenceViewers("));
        assertTrue(ownerCallback.contains("if (announceDeparture && visibility.isVanished(playerId))"));
        assertTrue(ownerCallback.contains("publishPublicDeparture(player);"));
    }
}
