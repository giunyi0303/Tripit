-- Apply to the TripIt schema selected by the connection.
SET @purchase_request_retry_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'purchase_requests'
          AND index_name = 'uq_purchase_requests_product_buyer'
    ),
    'ALTER TABLE purchase_requests
        ADD COLUMN active_buyer_id BIGINT GENERATED ALWAYS AS (
            CASE WHEN status IN (''REQUESTED'', ''ACCEPTED'', ''PAID'', ''TRANSFERRED'') THEN buyer_id END
        ) STORED,
        ADD UNIQUE INDEX uq_purchase_requests_active_product_buyer (product_id, active_buyer_id),
        ADD INDEX idx_purchase_requests_product_buyer (product_id, buyer_id, id),
        DROP INDEX uq_purchase_requests_product_buyer',
    'DO 0'
);
PREPARE purchase_request_retry_stmt FROM @purchase_request_retry_ddl;
EXECUTE purchase_request_retry_stmt;
DEALLOCATE PREPARE purchase_request_retry_stmt;
