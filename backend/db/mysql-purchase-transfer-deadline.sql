-- Apply to the TripIt schema selected by the connection.
SET @transfer_due_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'purchase_requests' AND column_name = 'transfer_due_at'
    ),
    'DO 0',
    'ALTER TABLE purchase_requests ADD COLUMN transfer_due_at DATETIME(6) NULL'
);
PREPARE transfer_due_stmt FROM @transfer_due_ddl;
EXECUTE transfer_due_stmt;
DEALLOCATE PREPARE transfer_due_stmt;
