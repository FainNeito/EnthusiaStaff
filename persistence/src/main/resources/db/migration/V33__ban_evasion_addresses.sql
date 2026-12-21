CREATE TABLE ban_evasion_addresses (
    sanction_id BINARY(16) NOT NULL,
    hmac_key_version INT UNSIGNED NOT NULL,
    equality_token BINARY(32) NOT NULL,
    bound_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (sanction_id, hmac_key_version, equality_token),
    INDEX idx_evasion_address (hmac_key_version, equality_token),
    CONSTRAINT fk_evasion_sanction FOREIGN KEY (sanction_id) REFERENCES sanctions(sanction_id)
) ENGINE=InnoDB;
