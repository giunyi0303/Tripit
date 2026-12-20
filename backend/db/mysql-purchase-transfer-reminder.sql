-- Apply to the TripIt schema selected by the connection.
SET @transfer_reminder_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'purchase_requests' AND column_name = 'transfer_reminded_at'
    ),
    'DO 0',
    'ALTER TABLE purchase_requests ADD COLUMN transfer_reminded_at DATETIME(6) NULL,
        ADD INDEX idx_purchase_transfer_reminder (status, transfer_reminded_at, transfer_due_at, id)'
);
PREPARE transfer_reminder_stmt FROM @transfer_reminder_ddl;
EXECUTE transfer_reminder_stmt;
DEALLOCATE PREPARE transfer_reminder_stmt;
