package net.enthusia.staff.persistence;

import net.enthusia.staff.common.security.ProtectedNetworkIdentity;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;

/** A login restriction on the original case, never a new sanction against a bystander. */
public final class BanEvasionGate {
    private static final int EXPECTED_ROWS = 1;
    private static final String ACTIVE = """
             JOIN cases c ON c.case_id=s.case_id AND c.target_id=s.target_id
             WHERE c.exact_reason_id IN ('evasion.ban','evasion.network-identity-ban')
             AND s.sanction_type IN ('BAN','NETWORK_BAN','NETWORK_IDENTITY_BAN')
             AND s.status='ACTIVE' AND s.inherited_from IS NULL
             AND c.state <> 'FULLY_OVERTURNED'
             AND (s.expiration_at IS NULL OR s.expiration_at > ?)
            """;
    private final DataSource db;

    public BanEvasionGate(DataSource db) {
        this.db = db;
    }

    public boolean blocked(UUID player, ProtectedNetworkIdentity identity, Instant now) {
        byte[] id = UuidBytes.toBytes(player);
        try (Connection c = db.getConnection()) {
            boolean direct = false;
            try (var q = c.prepareStatement("SELECT s.sanction_id FROM sanctions s " + ACTIVE
                    + " AND s.target_id=?")) {
                q.setTimestamp(1, Timestamp.from(now));
                q.setBytes(2, id);
                try (var rows = q.executeQuery()) {
                    while (rows.next()) {
                        direct = true;
                        bind(c, rows.getBytes(1), identity.equalityKeyVersion(), identity.equalityToken(), now);
                    }
                }
            }
            if (direct) return true;
            // Either pair orientation is valid. An exemption only applies to that specific source.
            try (var q = c.prepareStatement("""
                    SELECT 1 FROM ban_evasion_addresses b JOIN sanctions s ON s.sanction_id=b.sanction_id
                    """ + ACTIVE + """
                    AND b.hmac_key_version=? AND b.equality_token=?
                    AND NOT EXISTS (SELECT 1 FROM alt_relationships r
                        WHERE r.relationship_state IN ('SHARED_HOUSEHOLD','APPROVED_ALT','NOT_RELATED')
                        AND ((r.lower_player_id=? AND r.upper_player_id=s.target_id)
                          OR (r.lower_player_id=s.target_id AND r.upper_player_id=?)))
                    LIMIT 1
                    """)) {
                q.setTimestamp(1, Timestamp.from(now));
                q.setInt(2, identity.equalityKeyVersion());
                q.setBytes(3, identity.equalityToken());
                q.setBytes(4, id);
                q.setBytes(5, id);
                try (var rows = q.executeQuery()) {
                    return rows.next();
                }
            }
        } catch (SQLException ex) {
            throw new ModerationPersistenceException("Address restriction lookup failed", ex);
        }
    }

    private static void bind(Connection c, byte[] sanction, int version, byte[] token, Instant now)
            throws SQLException {
        try (var q = c.prepareStatement("""
                INSERT INTO ban_evasion_addresses(sanction_id,hmac_key_version,equality_token,bound_at)
                VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE bound_at=bound_at
                """)) {
            q.setBytes(1, sanction);
            q.setInt(2, version);
            q.setBytes(3, token);
            q.setTimestamp(4, Timestamp.from(now));
            q.executeUpdate();
        }
    }

    static boolean bindLast(Connection c, byte[] sanction, byte[] owner, Instant issued) throws SQLException {
        try (var q = c.prepareStatement("""
                SELECT hmac_key_version,equality_token,last_seen_at FROM network_identity_tokens
                WHERE player_id=? ORDER BY last_seen_at DESC LIMIT 2
                """)) {
            q.setBytes(1, owner);
            try (var rows = q.executeQuery()) {
                if (!rows.next()) return false;
                int version = rows.getInt(1);
                byte[] token = rows.getBytes(2);
                Timestamp seen = rows.getTimestamp(3);
                if (seen.toInstant().isAfter(issued) || (rows.next() && seen.equals(rows.getTimestamp(3)))) return false;
                bind(c, sanction, version, token, issued);
                return true;
            }
        }
    }

    public record Report(int active, int temporary, int unbound) {}
    private record Target(byte[] sanction, byte[] owner, Instant issued, Timestamp expiry) {}

    private static java.util.List<Target> activeTargets(Connection c, Instant now, boolean apply)
            throws SQLException {
        var targets = new ArrayList<Target>();
        try (var q = c.prepareStatement(
                "SELECT s.sanction_id,s.target_id,s.issued_at,s.expiration_at FROM sanctions s "
                + ACTIVE + " ORDER BY s.sanction_id" + (apply ? " FOR UPDATE" : ""))) {
            q.setTimestamp(1, Timestamp.from(now));
            try (var rows = q.executeQuery()) {
                while (rows.next()) targets.add(new Target(rows.getBytes(1), rows.getBytes(2),
                        rows.getTimestamp(3).toInstant(), rows.getTimestamp(4)));
            }
        }
        return targets;
    }

    public Report upgrade(Instant now, boolean apply, int keyVersion) {
        try (Connection c = db.getConnection()) {
            c.setAutoCommit(false);
            try {
                var targets = activeTargets(c, now, apply);
                int temporary = 0;
                int unbound = 0;
                for (Target target : targets) {
                    if (target.expiry() != null) {
                        temporary++;
                        if (apply) extend(c, target, now);
                    }
                    if (!hasBinding(c, target, keyVersion, apply)) unbound++;
                }
                c.commit();
                return new Report(targets.size(), temporary, unbound);
            } catch (SQLException | RuntimeException ex) {
                c.rollback();
                throw ex;
            }
        } catch (SQLException ex) {
            throw new ModerationPersistenceException("Ban evasion upgrade failed", ex);
        }
    }

    private static boolean hasBinding(Connection c, Target target, int keyVersion, boolean apply)
            throws SQLException {
        try (var q = c.prepareStatement("SELECT 1 FROM ban_evasion_addresses WHERE sanction_id=? AND hmac_key_version=?")) {
            q.setBytes(1, target.sanction());
            q.setInt(2, keyVersion);
            try (var rows = q.executeQuery()) {
                if (rows.next()) return true;
            }
            if (apply) {
                bindLast(c, target.sanction(), target.owner(), target.issued());
                try (var rows = q.executeQuery()) {
                    if (rows.next()) return true;
                }
            }
            return false;
        }
    }

    private static void extend(Connection c, Target target, Instant now) throws SQLException {
        try (var q = c.prepareStatement("""
                UPDATE sanctions SET expiration_at=NULL, revision=revision+1
                WHERE sanction_id=? AND status='ACTIVE' AND expiration_at>?
                """)) {
            q.setBytes(1, target.sanction());
            q.setTimestamp(2, Timestamp.from(now));
            if (q.executeUpdate() != EXPECTED_ROWS) throw new SQLException("Active ban changed");
        }
        try (var q = c.prepareStatement("""
                INSERT INTO sanction_events(event_id,sanction_id,event_type,actor_id,occurred_at,reason,
                    event_json,idempotency_key,case_id,subject_id,previous_status,resulting_status,
                    previous_expiration,origin_runtime)
                SELECT ?,?,'REPLACE_EXPIRATION',?,?,'Permanent ban evasion policy',?,?,case_id,target_id,
                    'ACTIVE','ACTIVE',?,'velocity' FROM sanctions WHERE sanction_id=?
                """)) {
            q.setBytes(1, UuidBytes.toBytes(UUID.randomUUID()));
            q.setBytes(2, target.sanction());
            q.setBytes(3, new byte[16]);
            q.setTimestamp(4, Timestamp.from(now));
            q.setString(5, "{\"previousExpiration\":\"" + target.expiry().toInstant() + "\"}");
            q.setString(6, "permanent-evasion:" + UuidBytes.fromBytes(target.sanction()));
            q.setTimestamp(7, target.expiry());
            q.setBytes(8, target.sanction());
            if (q.executeUpdate() != EXPECTED_ROWS) throw new SQLException("Missing sanction audit event");
        }
    }
}
