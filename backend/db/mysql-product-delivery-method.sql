-- Apply to the TripIt schema selected by the connection.
SET @delivery_method_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'products' AND column_name = 'delivery_method'
    ),
    'DO 0',
    'ALTER TABLE products ADD COLUMN delivery_method VARCHAR(20) NULL'
);
PREPARE delivery_method_stmt FROM @delivery_method_ddl;
EXECUTE delivery_method_stmt;
DEALLOCATE PREPARE delivery_method_stmt;
