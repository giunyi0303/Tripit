-- Apply to the TripIt schema selected by the connection.
SET @purchase_issue_decision_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'purchase_issue_reports'
          AND column_name = 'decision_reason'
    ),
    'DO 0',
    'ALTER TABLE purchase_issue_reports ADD COLUMN decision_reason VARCHAR(500) NULL'
);
PREPARE purchase_issue_decision_stmt FROM @purchase_issue_decision_ddl;
EXECUTE purchase_issue_decision_stmt;
DEALLOCATE PREPARE purchase_issue_decision_stmt;
