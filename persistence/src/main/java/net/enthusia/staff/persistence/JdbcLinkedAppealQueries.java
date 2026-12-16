package net.enthusia.staff.persistence;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import net.enthusia.staff.common.CaseId;
import net.enthusia.staff.domain.moderation.DiscordUserId;
import net.enthusia.staff.domain.website.LinkedAppealScope;
import net.enthusia.staff.domain.website.WebsiteAppealCandidate;
import net.enthusia.staff.domain.website.WebsiteLinkedPunishment;
import net.enthusia.staff.domain.website.WebsiteLinkedPunishmentPage;
import net.enthusia.staff.domain.website.WebsiteModerationException;

/** Current-link ownership, exact sanction history and cooldown queries for the signed website bridge. */
final class JdbcLinkedAppealQueries {
    private static final Duration COOLDOWN = Duration.ofDays(14);
    private static final List<String> APPEAL_TYPES = List.of(
            "BAN", "NETWORK_BAN", "NETWORK_IDENTITY_BAN", "MUTE", "PUBLIC_MUTE", "WARNING"
    );
    private static final List<String> APPEAL_STATES = List.of("ACTIVE", "APPLIED", "EXPIRED");
    private static final String FULLY_OVERTURNED = "FULLY_OVERTURNED";
    private static final String LIST_SQL = """
            SELECT s.sanction_id, s.case_id, s.target_id, s.sanction_type, s.status,
                   s.issued_at, s.expiration_at,
                   COALESCE(NULLIF(c.public_reason, ''), 'No public reason provided') AS public_reason,
                   (SELECT MAX(a.created_at) FROM website_appeal_requests a
                       WHERE a.punishment_id = s.sanction_id) AS last_appeal_at
            FROM discord_minecraft_links l
            JOIN sanctions s ON s.target_id = l.minecraft_player_id
            JOIN cases c ON c.case_id = s.case_id
            WHERE l.discord_user_id = ? AND l.unlinked_at IS NULL
              AND s.sanction_type IN ('BAN', 'NETWORK_BAN', 'NETWORK_IDENTITY_BAN', 'MUTE', 'PUBLIC_MUTE', 'WARNING')
              AND s.status IN ('ACTIVE', 'APPLIED', 'EXPIRED')
              AND c.state <> 'FULLY_OVERTURNED'
            """;
    private static final String ACTIVE_SQL = """
              AND s.status IN ('ACTIVE', 'APPLIED')
              AND (s.expiration_at IS NULL OR s.expiration_at > ?)
            """;
    private static final String EXPIRED_SQL = """
              AND (s.status = 'EXPIRED' OR (
                   s.status IN ('ACTIVE', 'APPLIED') AND s.expiration_at <= ?
              ))
            """;

    private JdbcLinkedAppealQueries() {
    }

    static WebsiteLinkedPunishmentPage list(
            DataSource dataSource, DiscordUserId discordUserId, LinkedAppealScope scope,
            Optional<UUID> minecraftUuid, Optional<String> encodedCursor, int limit, Instant now
    ) {
        requireValidQuery(discordUserId, scope, minecraftUuid, encodedCursor, limit, now);
        Optional<WebsitePunishmentProjection.Cursor> cursor = WebsitePunishmentProjection.decodeCursor(encodedCursor);
        return JdbcTransactionSupport.execute(dataSource, "Unable to list linked punishments", connection -> {
            if (minecraftUuid.isPresent()) {
                requireCurrentLink(connection, discordUserId, minecraftUuid.orElseThrow());
            }
            return readPage(connection, discordUserId, scope, minecraftUuid, cursor, limit, now);
        });
    }

    private static void requireValidQuery(
            DiscordUserId discordUserId, LinkedAppealScope scope,
            Optional<UUID> minecraftUuid, Optional<String> encodedCursor, int limit, Instant now
    ) {
        if (discordUserId == null || scope == null || minecraftUuid == null || encodedCursor == null
                || limit < 1 || limit > 100 || now == null) {
            throw invalid("INVALID_LINKED_APPEAL_QUERY", "The linked punishment query is invalid");
        }
    }

    private static WebsiteLinkedPunishmentPage readPage(
            Connection connection, DiscordUserId discordUserId, LinkedAppealScope scope,
            Optional<UUID> minecraftUuid, Optional<WebsitePunishmentProjection.Cursor> cursor,
            int limit, Instant now
    ) throws SQLException {
        String sql = pageSql(scope, minecraftUuid, cursor);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bindPageParameters(statement, discordUserId, scope, minecraftUuid, cursor, limit, now);
            List<WebsiteLinkedPunishment> items = new ArrayList<>();
            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    items.add(readPunishment(result, now));
                }
            }
            Optional<String> nextCursor = Optional.empty();
            if (items.size() > limit) {
                items.removeLast();
                WebsiteAppealCandidate last = items.getLast().candidate();
                nextCursor = Optional.of(WebsitePunishmentProjection.encodeCursor(last.issuedAt(), last.punishmentId()));
            }
            return new WebsiteLinkedPunishmentPage(items, nextCursor);
        }
    }

    private static String pageSql(
            LinkedAppealScope scope, Optional<UUID> minecraftUuid,
            Optional<WebsitePunishmentProjection.Cursor> cursor
    ) {
        return LIST_SQL + (minecraftUuid.isPresent() ? " AND s.target_id = ?" : "")
                + switch (scope) {
                    case ACTIVE -> ACTIVE_SQL;
                    case EXPIRED -> EXPIRED_SQL;
                    case ALL -> "";
                }
                + (cursor.isPresent() ? " AND (s.issued_at < ? OR (s.issued_at = ? AND s.sanction_id < ?))" : "")
                + " ORDER BY s.issued_at DESC, s.sanction_id DESC LIMIT ?";
    }

    private static void bindPageParameters(
            PreparedStatement statement, DiscordUserId discordUserId, LinkedAppealScope scope,
            Optional<UUID> minecraftUuid, Optional<WebsitePunishmentProjection.Cursor> cursor,
            int limit, Instant now
    ) throws SQLException {
        int index = 1;
        statement.setBigDecimal(index++, new BigDecimal(discordUserId.value()));
        if (minecraftUuid.isPresent()) {
            statement.setBytes(index++, UuidBytes.toBytes(minecraftUuid.orElseThrow()));
        }
        if (scope != LinkedAppealScope.ALL) {
            statement.setTimestamp(index++, Timestamp.from(now));
        }
        if (cursor.isPresent()) {
            WebsitePunishmentProjection.Cursor value = cursor.orElseThrow();
            statement.setTimestamp(index++, Timestamp.from(value.issuedAt()));
            statement.setTimestamp(index++, Timestamp.from(value.issuedAt()));
            statement.setBytes(index++, UuidBytes.toBytes(value.sanctionId()));
        }
        statement.setInt(index, limit + 1);
    }

    private static WebsiteLinkedPunishment readPunishment(ResultSet result, Instant now) throws SQLException {
        Instant expiration = instant(result, "expiration_at");
        WebsiteAppealCandidate candidate = new WebsiteAppealCandidate(
                UuidBytes.fromBytes(result.getBytes("sanction_id")),
                new CaseId(result.getString("case_id")),
                result.getString("sanction_type"),
                result.getString("public_reason"),
                result.getTimestamp("issued_at").toInstant()
        );
        return new WebsiteLinkedPunishment(candidate, UuidBytes.fromBytes(result.getBytes("target_id")),
                active(result.getString("status"), expiration, now), Optional.ofNullable(expiration),
                nextAppealAt(instant(result, "last_appeal_at"), now));
    }

    static boolean active(String status, Instant expiration, Instant now) {
        return ("ACTIVE".equals(status) || "APPLIED".equals(status))
                && (expiration == null || expiration.isAfter(now));
    }

    static Optional<Instant> nextAppealAt(Instant lastAppealAt, Instant now) {
        return Optional.ofNullable(lastAppealAt).map(value -> value.plus(COOLDOWN))
                .filter(value -> value.isAfter(now));
    }

    static void requireAccount(DiscordUserId discordUserId, String accountId) {
        if (discordUserId == null || accountId == null || !websiteAccountId(discordUserId).equals(accountId)) {
            throw invalid("INVALID_ACCOUNT_ID", "The website account does not match the Discord identity");
        }
    }

    /** Matches enthusia-site websiteAppealAccountId for a Discord session, not UUID.nameUUIDFromBytes. */
    static String websiteAccountId(DiscordUserId discordUserId) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(
                    ("enthusia:website-account:v1:discord:" + discordUserId.value()).getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
        digest[6] = (byte) ((digest[6] & 0x0f) | 0x50);
        digest[8] = (byte) ((digest[8] & 0x3f) | 0x80);
        ByteBuffer bytes = ByteBuffer.wrap(digest);
        return new UUID(bytes.getLong(), bytes.getLong()).toString();
    }

    static OwnedSanction lockSanction(
            Connection connection, UUID punishmentId, DiscordUserId discordUserId, UUID minecraftUuid
    ) throws SQLException {
        // Lock the sanction before the link; all submitters contend on the same existing sanction row.
        OwnedSanction sanction;
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT s.case_id, s.sanction_type, s.status, c.state AS case_state, p.current_username
                FROM sanctions s
                JOIN cases c ON c.case_id = s.case_id
                JOIN players p ON p.player_id = s.target_id
                WHERE s.sanction_id = ? AND s.target_id = ?
                FOR UPDATE
                """)) {
            statement.setBytes(1, UuidBytes.toBytes(punishmentId));
            statement.setBytes(2, UuidBytes.toBytes(minecraftUuid));
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw notFound();
                }
                sanction = new OwnedSanction(new CaseId(result.getString("case_id")),
                        result.getString("sanction_type"), result.getString("status"),
                        result.getString("case_state"), result.getString("current_username"));
            }
        }
        requireCurrentLink(connection, discordUserId, minecraftUuid);
        return sanction;
    }

    private static void requireCurrentLink(Connection connection, DiscordUserId discordUserId, UUID minecraftUuid)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT link_id FROM discord_minecraft_links
                WHERE active_minecraft_player_id = ? AND discord_user_id = ? AND unlinked_at IS NULL
                FOR UPDATE
                """)) {
            statement.setBytes(1, UuidBytes.toBytes(minecraftUuid));
            statement.setBigDecimal(2, new BigDecimal(discordUserId.value()));
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new WebsiteModerationException(WebsiteModerationException.Kind.NOT_FOUND,
                            "LINKED_ACCOUNT_NOT_FOUND", "The Minecraft account is not linked to this Discord identity");
                }
            }
        }
    }

    static void requireAppealable(OwnedSanction sanction) {
        if (!APPEAL_TYPES.contains(sanction.type()) || !APPEAL_STATES.contains(sanction.status())
                || FULLY_OVERTURNED.equals(sanction.caseState())) {
            throw new WebsiteModerationException(WebsiteModerationException.Kind.CONFLICT,
                    "PUNISHMENT_NOT_APPEALABLE", "That punishment is not appealable");
        }
    }

    static void requireCooldown(Connection connection, UUID punishmentId, Instant now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT created_at FROM website_appeal_requests
                WHERE punishment_id = ? ORDER BY created_at DESC, appeal_id DESC LIMIT 1
                """)) {
            statement.setBytes(1, UuidBytes.toBytes(punishmentId));
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    Optional<Instant> next = nextAppealAt(result.getTimestamp("created_at").toInstant(), now);
                    if (next.isPresent()) {
                        throw new WebsiteModerationException(WebsiteModerationException.Kind.CONFLICT,
                                "APPEAL_COOLDOWN", "This punishment can be appealed once every 14 days",
                                next.orElseThrow());
                    }
                }
            }
        }
    }

    static Optional<UUID> replay(
            Connection connection, UUID punishmentId, String accountId, byte[] accountToken,
            String idempotencyKey, String reason
    ) throws SQLException {
        // Submission events are immutable even if a later edit changes the appeal's current reason or key.
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT a.appeal_id, e.note, e.idempotency_key
                FROM website_appeal_requests a
                JOIN website_appeal_events e ON e.appeal_id = a.appeal_id
                WHERE a.punishment_id = ? AND a.player_account_token = ? AND a.player_account_id = ?
                  AND e.event_type IN ('SUBMITTED', 'RESUBMITTED') AND e.idempotency_key = ?
                FOR UPDATE
                """)) {
            statement.setBytes(1, UuidBytes.toBytes(punishmentId));
            statement.setBytes(2, accountToken);
            statement.setString(3, accountId);
            statement.setString(4, idempotencyKey);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }
                UUID appealId = UuidBytes.fromBytes(result.getBytes("appeal_id"));
                if (!reason.equals(result.getString("note")) || !idempotencyKey.equals(result.getString("idempotency_key"))
                        || result.next()) {
                    throw new WebsiteModerationException(WebsiteModerationException.Kind.CONFLICT,
                            "APPEAL_IDEMPOTENCY_CONFLICT", "The appeal key conflicts with prior state");
                }
                return Optional.of(appealId);
            }
        }
    }

    private static Instant instant(ResultSet result, String column) throws SQLException {
        Timestamp value = result.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static WebsiteModerationException invalid(String code, String message) {
        return new WebsiteModerationException(WebsiteModerationException.Kind.INVALID, code, message);
    }

    private static WebsiteModerationException notFound() {
        return new WebsiteModerationException(WebsiteModerationException.Kind.NOT_FOUND,
                "PUNISHMENT_NOT_FOUND", "The punishment could not be found");
    }

    record OwnedSanction(CaseId caseId, String type, String status, String caseState, String username) {
    }
}
