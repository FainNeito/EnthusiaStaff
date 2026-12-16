package net.enthusia.staff.paper.punishment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import net.enthusia.staff.domain.player.PlayerIdentity;
import net.enthusia.staff.domain.player.PlayerPlatform;
import org.junit.jupiter.api.Test;

class PunishmentTargetPickerHolderTest {
    @Test
    void carriesTheOnlineNameWhenTheDirectoryOnlyKnowsTheSelectedUuid() {
        UUID id = UUID.randomUUID();
        var target = new PunishmentTargetPickerHolder.Target(id, "OnlinePlayer");
        var unnamed = new PlayerIdentity(id, Optional.empty(), PlayerPlatform.JAVA, Instant.EPOCH, Instant.EPOCH);

        assertEquals(new PlayerIdentity(id, Optional.of("OnlinePlayer"), PlayerPlatform.JAVA,
                Instant.EPOCH, Instant.EPOCH), target.withFallbackName(unnamed));
    }

    @Test
    void keepsAuthoritativeNamesAndDoesNotAssociateThePickerNameWithAnotherUuid() {
        UUID id = UUID.randomUUID();
        var target = new PunishmentTargetPickerHolder.Target(id, "OnlinePlayer");
        var named = new PlayerIdentity(id, Optional.of("KnownPlayer"), PlayerPlatform.JAVA,
                Instant.EPOCH, Instant.EPOCH);
        var differentPlayer = new PlayerIdentity(UUID.randomUUID(), Optional.empty(), PlayerPlatform.JAVA,
                Instant.EPOCH, Instant.EPOCH);

        assertSame(named, target.withFallbackName(named));
        assertSame(differentPlayer, target.withFallbackName(differentPlayer));
    }
}
