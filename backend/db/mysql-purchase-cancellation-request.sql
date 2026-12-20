-- Apply to the TripIt schema selected by the connection.
SET @cancellation_request_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'purchase_requests' AND column_name = 'cancellation_requested_at'
    ),
    'DO 0',
    'ALTER TABLE purchase_requests ADD COLUMN cancellation_requested_at DATETIME(6) NULL'
);
PREPARE cancellation_request_stmt FROM @cancellation_request_ddl;
EXECUTE cancellation_request_stmt;
DEALLOCATE PREPARE cancellation_request_stmt;
