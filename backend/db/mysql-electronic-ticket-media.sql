-- Apply to the TripIt schema selected by the connection.
SET @ticket_media_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'electronic_tickets' AND column_name = 'pdf'
    ),
    'ALTER TABLE electronic_tickets RENAME COLUMN pdf TO contents, ADD COLUMN media_type VARCHAR(32) NOT NULL DEFAULT ''application/pdf''',
    'DO 0'
);
PREPARE ticket_media_stmt FROM @ticket_media_ddl;
EXECUTE ticket_media_stmt;
DEALLOCATE PREPARE ticket_media_stmt;
