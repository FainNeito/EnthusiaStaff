ALTER TABLE website_appeal_requests
    DROP INDEX uq_website_appeal_punishment,
    ADD INDEX idx_website_appeal_attempt_history (punishment_id, created_at, appeal_id),
    MODIFY COLUMN player_username VARCHAR(32) NULL;
