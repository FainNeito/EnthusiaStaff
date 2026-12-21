package net.enthusia.staff.persistence;

import net.enthusia.staff.common.security.ProtectedNetworkIdentity;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BanEvasionGateTest {
    @Test
    void exactAddressExemptionRevocationAndConversion() throws Exception {
        var db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL");
        var owner = new UUID(0, 1);
        var visitor = new UUID(0, 2);
        var now = Instant.now();
        var ip = new ProtectedNetworkIdentity(1, new byte[32], 1, new byte[29]);
        var other = new ProtectedNetworkIdentity(2, new byte[32], 1, new byte[29]);
        try (var c = db.getConnection(); var q = c.createStatement()) {
            q.execute("CREATE TABLE cases(case_id INT, exact_reason_id VARCHAR, state VARCHAR, target_id BINARY(16))");
            q.execute("CREATE TABLE sanctions(sanction_id BINARY(16) PRIMARY KEY, case_id INT, target_id BINARY(16), status VARCHAR, sanction_type VARCHAR, expiration_at TIMESTAMP, inherited_from BINARY(16), issued_at TIMESTAMP, revision BIGINT DEFAULT 0)");
            q.execute("CREATE TABLE sanction_events(event_id BINARY(16), sanction_id BINARY(16), event_type VARCHAR, actor_id BINARY(16), occurred_at TIMESTAMP, reason VARCHAR, event_json VARCHAR, idempotency_key VARCHAR UNIQUE, case_id INT, subject_id BINARY(16), previous_status VARCHAR, resulting_status VARCHAR, previous_expiration TIMESTAMP, origin_runtime VARCHAR)");
            q.execute("CREATE TABLE alt_relationships(lower_player_id BINARY(16), upper_player_id BINARY(16), relationship_state VARCHAR)");
            q.execute("CREATE TABLE network_identity_tokens(player_id BINARY(16), hmac_key_version INT, equality_token BINARY(32), last_seen_at TIMESTAMP)");
            try (var stream = getClass().getResourceAsStream("/db/migration/V33__ban_evasion_addresses.sql")) {
                q.execute(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            }
            String a = "X'00000000000000000000000000000001'";
            String b = "X'00000000000000000000000000000002'";
            q.execute("INSERT INTO cases VALUES (1,'evasion.ban','OPEN'," + a + "),(2,'evasion.mute','OPEN'," + a + ")");
            q.execute("INSERT INTO sanctions VALUES (" + a + ",1," + a + ",'ACTIVE','NETWORK_BAN',DATEADD(DAY,5,NOW()),NULL,NOW(),0),(" + b + ",2," + a + ",'ACTIVE','NETWORK_BAN',DATEADD(DAY,5,NOW()),NULL,NOW(),0)");
            var gate = new BanEvasionGate(db);
            assertEquals(1, gate.upgrade(now, false, 1).temporary());
            assertEquals(1, gate.upgrade(now, true, 1).temporary());
            assertEquals(0, gate.upgrade(now, true, 1).temporary());
            try (var rs = q.executeQuery("SELECT COUNT(*) FROM sanctions WHERE expiration_at IS NOT NULL")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1));
            }
            assertFalse(gate.blocked(visitor, ip, now));
            assertTrue(gate.blocked(owner, ip, now));
            assertTrue(gate.blocked(visitor, ip, now));
            assertFalse(gate.blocked(visitor, other, now));
            q.execute("INSERT INTO alt_relationships VALUES (" + b + "," + a + ",'SHARED_HOUSEHOLD')");
            assertFalse(gate.blocked(visitor, ip, now));
            assertTrue(gate.blocked(owner, ip, now));
            q.execute("UPDATE alt_relationships SET relationship_state='APPROVED_ALT'");
            assertFalse(gate.blocked(visitor, ip, now));
            q.execute("UPDATE alt_relationships SET relationship_state='SAME_NETWORK'");
            assertTrue(gate.blocked(visitor, ip, now));
            q.execute("DELETE FROM alt_relationships");
            verifyLifecycle(q, gate, visitor, ip, now);
        }
    }

    private static void verifyLifecycle(java.sql.Statement q, BanEvasionGate gate, UUID visitor,
                                        ProtectedNetworkIdentity ip, Instant now) throws java.sql.SQLException {
        q.execute("UPDATE cases SET state='FULLY_OVERTURNED'");
        assertFalse(gate.blocked(visitor, ip, now));
        q.execute("UPDATE cases SET state='OPEN'");
        q.execute("UPDATE sanctions SET inherited_from=target_id");
        assertEquals(0, gate.upgrade(now, true, 1).active());
        q.execute("UPDATE sanctions SET inherited_from=NULL,expiration_at=DATEADD(DAY,-1,NOW())");
        assertEquals(0, gate.upgrade(now, true, 1).active());
        assertFalse(gate.blocked(visitor, ip, now));
        q.execute("UPDATE sanctions SET expiration_at=NULL");
        q.execute("DELETE FROM ban_evasion_addresses");
        q.execute("INSERT INTO network_identity_tokens SELECT target_id,1,X'00',DATEADD(HOUR,-1,NOW()) FROM cases WHERE case_id=1");
        assertEquals(0, gate.upgrade(now, true, 1).unbound());
        assertTrue(gate.blocked(visitor, ip, now));
        assertEquals(1, gate.upgrade(now, true, 2).unbound());
        try (var rs = q.executeQuery("SELECT COUNT(*) FROM sanction_events WHERE case_id=1 AND previous_expiration IS NOT NULL")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        }
        var distinct = new byte[32];
        distinct[0] = 1;
        assertFalse(gate.blocked(visitor, new ProtectedNetworkIdentity(1, distinct, 1, new byte[29]), now));
        q.execute("UPDATE sanctions SET status='REVOKED'");
        assertFalse(gate.blocked(visitor, ip, now));
    }
}
