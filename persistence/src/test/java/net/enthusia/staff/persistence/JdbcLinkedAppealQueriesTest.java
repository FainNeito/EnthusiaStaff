package net.enthusia.staff.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import net.enthusia.staff.domain.moderation.DiscordUserId;
import net.enthusia.staff.domain.website.WebsiteAppealView;
import net.enthusia.staff.domain.website.WebsiteModerationException;
import org.junit.jupiter.api.Test;

final class JdbcLinkedAppealQueriesTest {
    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    void websiteAccountIdMatchesTheWebsiteSha256UuidContract() {
        DiscordUserId discord = new DiscordUserId("111111111111111111");
        String expected = "691fdc67-5bc9-5b55-a8da-0267edf42ec3";
        assertEquals(expected, JdbcLinkedAppealQueries.websiteAccountId(discord));
        JdbcLinkedAppealQueries.requireAccount(discord, expected);
        assertEquals("INVALID_ACCOUNT_ID", assertThrows(WebsiteModerationException.class,
                () -> JdbcLinkedAppealQueries.requireAccount(discord, "de6a032f-ce86-58cf-8d76-52a033eac08f")).code());
    }

    @Test
    void cooldownIsExactlyFourteenDaysAndDoesNotDependOnPunishmentExpiry() {
        Instant next = NOW.plus(Duration.ofDays(14));
        assertEquals(Optional.of(next), JdbcLinkedAppealQueries.nextAppealAt(NOW, next.minusNanos(1)));
        assertEquals(Optional.empty(), JdbcLinkedAppealQueries.nextAppealAt(NOW, next));
        assertEquals(Optional.empty(), JdbcLinkedAppealQueries.nextAppealAt(null, NOW));
        assertTrue(JdbcLinkedAppealQueries.active("ACTIVE", null, NOW));
        assertTrue(JdbcLinkedAppealQueries.active("APPLIED", NOW.plusSeconds(1), NOW));
        assertFalse(JdbcLinkedAppealQueries.active("ACTIVE", NOW, NOW));
        assertFalse(JdbcLinkedAppealQueries.active("EXPIRED", null, NOW));
    }

    @Test
    void validatesThirtyTwoCharacterNamesAndExistingBedrockAliasConvention() {
        assertTrue(WebsiteAppealView.validPlayerUsername("A".repeat(32)));
        assertTrue(WebsiteAppealView.validPlayerUsername("*" + "B".repeat(31)));
        assertFalse(WebsiteAppealView.validPlayerUsername("A".repeat(33)));
        assertFalse(WebsiteAppealView.validPlayerUsername(null));
        assertFalse(WebsiteAppealView.validPlayerUsername("*" + "B".repeat(32)));
    }
}
