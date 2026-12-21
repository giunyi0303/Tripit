-- Apply to the TripIt schema selected by the connection.
SET @member_role_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'members' AND column_name = 'member_role'
    ),
    'DO 0',
    'ALTER TABLE members ADD COLUMN member_role VARCHAR(20) NOT NULL DEFAULT ''USER'''
);
PREPARE member_role_stmt FROM @member_role_ddl;
EXECUTE member_role_stmt;
DEALLOCATE PREPARE member_role_stmt;
