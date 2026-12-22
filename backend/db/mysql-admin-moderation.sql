-- Apply to the existing TripIt schema. Safe to run again.
SET @tripit_ddl = (
    SELECT IF(COUNT(*) = 0, 'ALTER TABLE members ADD COLUMN trading_restricted BOOLEAN NOT NULL DEFAULT FALSE', 'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'members' AND column_name = 'trading_restricted'
);
PREPARE tripit_statement FROM @tripit_ddl;
EXECUTE tripit_statement;
DEALLOCATE PREPARE tripit_statement;

SET @tripit_ddl = (
    SELECT IF(COUNT(*) = 0, 'ALTER TABLE members ADD COLUMN restriction_version INT NOT NULL DEFAULT 0', 'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'members' AND column_name = 'restriction_version'
);
PREPARE tripit_statement FROM @tripit_ddl;
EXECUTE tripit_statement;
DEALLOCATE PREPARE tripit_statement;

SET @tripit_ddl = (
    SELECT IF(COUNT(*) = 0, 'ALTER TABLE products ADD COLUMN admin_stopped BOOLEAN NOT NULL DEFAULT FALSE', 'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'products' AND column_name = 'admin_stopped'
);
PREPARE tripit_statement FROM @tripit_ddl;
EXECUTE tripit_statement;
DEALLOCATE PREPARE tripit_statement;

CREATE TABLE IF NOT EXISTS admin_moderation_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_id BIGINT NULL,
    member_id BIGINT NULL,
    action VARCHAR(24) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    actor_login_id VARCHAR(50) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_admin_events_product (product_id, id),
    INDEX idx_admin_events_member (member_id, id),
    FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE,
    FOREIGN KEY (member_id) REFERENCES members(id) ON DELETE CASCADE
);
