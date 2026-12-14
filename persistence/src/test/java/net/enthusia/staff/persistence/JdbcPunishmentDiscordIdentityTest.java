package net.enthusia.staff.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Covers the identity enrichment behind the punishment Discord cards. The fake
 * ResultSet deliberately throws from {@code getString("discord_user_id")}: the
 * column is DECIMAL(20,0) UNSIGNED and must be read via getBigDecimal like every
 * other reader in this codebase, so a regression to getString fails here instead
 * of silently dropping names and mentions in production.
 */
final class JdbcPunishmentDiscordIdentityTest {
    private static final UUID TARGET = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final BigDecimal DISCORD_ID = new BigDecimal("846729778400460871");

    @Test
    void linkedPlayerAddsNameAndDiscordIdToPayload() {
        Map<String, Object> payload = new HashMap<>();
        JdbcPunishmentDiscordIdentity.appendVerifiedCurrentIdentity(
                connection("Steve_07", DISCORD_ID, true), TARGET, payload);
        assertEquals("Steve_07", payload.get("targetName"));
        assertEquals("846729778400460871", payload.get("targetDiscordUserId"));
    }

    @Test
    void unlinkedPlayerAddsNameOnly() {
        Map<String, Object> payload = new HashMap<>();
        JdbcPunishmentDiscordIdentity.appendVerifiedCurrentIdentity(
                connection("Steve_07", null, true), TARGET, payload);
        assertEquals("Steve_07", payload.get("targetName"));
        assertFalse(payload.containsKey("targetDiscordUserId"));
    }

    @Test
    void missingPlayerLeavesPayloadUntouched() {
        Map<String, Object> payload = new HashMap<>();
        JdbcPunishmentDiscordIdentity.appendVerifiedCurrentIdentity(
                connection(null, null, false), TARGET, payload);
        assertEquals(Map.of(), payload);
    }

    @Test
    void currentUsernameResolvesNameForHandBuiltPayloads() {
        assertEquals(Optional.of("StaffName"),
                JdbcPunishmentDiscordIdentity.currentUsername(
                        connection("StaffName", null, true), TARGET));
    }

    private static Connection connection(String username, BigDecimal discordId, boolean hasRow) {
        // The lookup calls next() exactly once, so a constant answer is faithful here.
        ResultSet resultSet = proxy(ResultSet.class, (proxy, method, args) -> switch (method.getName()) {
            case "next" -> hasRow;
            case "getString" -> {
                if ("current_username".equals(args[0])) {
                    yield username;
                }
                throw new SQLException("discord_user_id must be read via getBigDecimal");
            }
            case "getBigDecimal" -> discordId;
            case "close" -> null;
            default -> throw new UnsupportedOperationException(method.getName());
        });
        PreparedStatement statement = proxy(PreparedStatement.class, (proxy, method, args) -> switch (method.getName()) {
            case "setBytes" -> null;
            case "executeQuery" -> resultSet;
            case "close" -> null;
            default -> throw new UnsupportedOperationException(method.getName());
        });
        return proxy(Connection.class, (proxy, method, args) -> switch (method.getName()) {
            case "prepareStatement" -> statement;
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(), new Class<?>[]{type}, handler));
    }
}
