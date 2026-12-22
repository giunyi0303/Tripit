-- Select the existing TripIt schema before applying. Safe to run again.
-- Historical event times and operators remain unknown when no original record exists.
CREATE TABLE IF NOT EXISTS purchase_issue_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    request_id BIGINT NOT NULL,
    action VARCHAR(24) NOT NULL,
    previous_status VARCHAR(20) NULL,
    status VARCHAR(20) NULL,
    reason VARCHAR(500) NULL,
    amount INT NULL,
    actor_login_id VARCHAR(50) NULL,
    actor_nickname VARCHAR(50) NULL,
    created_at DATETIME(6) NOT NULL,
    INDEX idx_purchase_issue_history_request (request_id, id),
    FOREIGN KEY (request_id) REFERENCES purchase_issue_reports(request_id) ON DELETE CASCADE
);

SET @tripit_ddl = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE purchase_requests ADD COLUMN transferred_at DATETIME(6) NULL',
        'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'purchase_requests' AND column_name = 'transferred_at'
);
PREPARE tripit_statement FROM @tripit_ddl;
EXECUTE tripit_statement;
DEALLOCATE PREPARE tripit_statement;

SET @tripit_ddl = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE purchase_requests ADD COLUMN completed_at DATETIME(6) NULL',
        'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'purchase_requests' AND column_name = 'completed_at'
);
PREPARE tripit_statement FROM @tripit_ddl;
EXECUTE tripit_statement;
DEALLOCATE PREPARE tripit_statement;
