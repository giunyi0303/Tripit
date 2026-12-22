-- Apply to the existing schema before running the updated app. Existing members are preserved.
SET @tripit_ddl = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE member_oauth_accounts ADD COLUMN nickname_configured BOOLEAN NOT NULL DEFAULT FALSE',
        'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'member_oauth_accounts' AND column_name = 'nickname_configured'
);
PREPARE tripit_statement FROM @tripit_ddl;
EXECUTE tripit_statement;
DEALLOCATE PREPARE tripit_statement;
