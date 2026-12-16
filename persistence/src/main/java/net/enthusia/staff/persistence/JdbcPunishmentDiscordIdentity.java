package net.enthusia.staff.persistence;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Snapshots the punished player's current Minecraft name and verified Discord link
 * into a Discord outbox payload, so the #in-game-punishments card can show who was
 * punished instead of a bare UUID.
 *
 * <p>Ported from the stalled draft PR #579 onto current main. Presentation only:
 * the lookup never mutates account links, never emits historical or unlinked
 * Discord IDs, and never fails the punishment write — identity is optional and
 * the payload simply omits it when unavailable.</p>
 */
final class JdbcPunishmentDiscordIdentity {
    private static final String LOOKUP = """
            SELECT p.current_username, link.discord_user_id
            FROM players p
            LEFT JOIN discord_minecraft_links link
                ON link.minecraft_player_id = p.player_id
                AND link.unlinked_at IS NULL
            WHERE p.player_id = ?
            LIMIT 1
            """;

    private JdbcPunishmentDiscordIdentity() {
    }

    /** Adds {@code targetName} and {@code targetDiscordUserId} to the payload when known. */
    static void appendVerifiedCurrentIdentity(Connection connection, UUID targetId,
            Map<String, Object> discordPayload) {
        lookup(connection, targetId).ifPresent(identity -> {
            identity.minecraftName().ifPresent(name -> discordPayload.put("targetName", name));
            identity.discordUserId().ifPresent(id -> discordPayload.put("targetDiscordUserId", id));
        });
    }

    /** Name-only lookup for producers that assemble their payload JSON by hand. */
    static Optional<String> currentUsername(Connection connection, UUID targetId) {
        return lookup(connection, targetId).flatMap(Identity::minecraftName);
    }

    private static Optional<Identity> lookup(Connection connection, UUID targetId) {
        if (connection == null || targetId == null) {
            return Optional.empty();
        }
        try (PreparedStatement query = connection.prepareStatement(LOOKUP)) {
            query.setBytes(1, UuidBytes.toBytes(targetId));
            try (ResultSet row = query.executeQuery()) {
                if (!row.next()) {
                    return Optional.empty();
                }
                String username = row.getString("current_username");
                // discord_user_id is DECIMAL(20,0) UNSIGNED: read it the way every other
                // reader in this codebase does, never via getString.
                BigDecimal discord = row.getBigDecimal("discord_user_id");
                String discordId = discord == null ? null : discord.toBigIntegerExact().toString();
                return Optional.of(new Identity(
                        safeMinecraftName(username) ? Optional.of(username) : Optional.empty(),
                        safeDiscordId(discordId) ? Optional.of(discordId) : Optional.empty()
                ));
            }
        } catch (SQLException | ArithmeticException ignored) {
            // Identity is optional presentation. Never roll back a punishment because
            // the link projection is temporarily unavailable.
            return Optional.empty();
        }
    }

    static boolean safeMinecraftName(String value) {
        return value != null && value.matches("[A-Za-z0-9_ .-]{1,32}");
    }

    static boolean safeDiscordId(String value) {
        if (value == null || !value.matches("[1-9][0-9]{15,19}")) {
            return false;
        }
        try {
            Long.parseUnsignedLong(value);
            return true;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    private record Identity(Optional<String> minecraftName, Optional<String> discordUserId) {
    }
}
