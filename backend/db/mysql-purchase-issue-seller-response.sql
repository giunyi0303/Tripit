-- Apply to the TripIt schema selected by the connection.
SET @seller_response_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'purchase_issue_reports'
          AND column_name = 'seller_response'
    ),
    'DO 0',
    'ALTER TABLE purchase_issue_reports ADD COLUMN seller_response VARCHAR(1000) NULL'
);
PREPARE seller_response_stmt FROM @seller_response_ddl;
EXECUTE seller_response_stmt;
DEALLOCATE PREPARE seller_response_stmt;
