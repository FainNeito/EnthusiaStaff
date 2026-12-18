package net.enthusia.staff.persistence;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import net.enthusia.staff.domain.auth.StaffRank;
import net.enthusia.staff.domain.sanction.SanctionStatus;

/** Storage proof for the dedicated recovery route. Never used for ordinary sanction changes. */
final class ImportedBanRecoveryGuard {
    private ImportedBanRecoveryGuard() {
    }

    static boolean verify(Connection connection, ExactSanctionRow row) throws SQLException {
        if (row.issuerRank() != StaffRank.SYSTEM || row.status() != SanctionStatus.ACTIVE) {
            return false;
        }
        String expectedType;
        // The exact mutation has already locked the case and its sanctions.
        try (var query = connection.prepareStatement("""
                SELECT m.source_system, m.mapping_state, m.source_table, m.external_id,
                    c.idempotency_key, c.actor_id, c.actor_rank, c.sanction_family,
                    c.configuration_version, c.exact_reason_id
                FROM migration_mappings m JOIN cases c ON c.case_id = m.case_id
                WHERE m.case_id = ?
                FOR UPDATE
                """)) {
            query.setString(1, row.caseId().value());
            try (var mapping = query.executeQuery()) {
                if (!mapping.next() || !"LITEBANS".equals(mapping.getString("source_system"))
                        || !"IMPORTED".equals(mapping.getString("mapping_state"))
                        || !"SYSTEM".equals(mapping.getString("actor_rank"))
                        || !new UUID(0L, 1L).equals(UuidBytes.fromBytes(mapping.getBytes("actor_id")))
                        || !"legacy".equals(mapping.getString("sanction_family"))
                        || !"litebans-import-v1".equals(mapping.getString("configuration_version"))
                        || !("litebans:" + mapping.getString("source_table") + ":" + mapping.getString("external_id"))
                                .equals(mapping.getString("idempotency_key"))) {
                    return false;
                }
                expectedType = switch (mapping.getString("exact_reason_id")) {
                    case "legacy.litebans.ban" -> "NETWORK_BAN";
                    case "legacy.litebans.ip_ban" -> "NETWORK_IDENTITY_BAN";
                    default -> null;
                };
                if (expectedType == null || mapping.next()) {
                    return false;
                }
            }
        }
        try (var query = connection.prepareStatement("""
                SELECT sanction_id, sanction_type FROM sanctions
                WHERE case_id = ? AND inherited_from IS NULL
                FOR UPDATE
                """)) {
            query.setString(1, row.caseId().value());
            try (var sanctions = query.executeQuery()) {
                return sanctions.next()
                        && row.sanctionId().equals(UuidBytes.fromBytes(sanctions.getBytes("sanction_id")))
                        && expectedType.equals(sanctions.getString("sanction_type"))
                        && !sanctions.next();
            }
        }
    }
}
