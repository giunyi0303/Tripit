-- Apply to the selected application schema. Safe to run again; preserves notification history.
SET @tripit_ddl = (
 SELECT IF(COUNT(*) = 0, 'ALTER TABLE course_alert_hits ADD COLUMN hidden_at DATETIME(6) NULL', 'SELECT 1')
 FROM information_schema.columns
 WHERE table_schema = DATABASE() AND table_name = 'course_alert_hits' AND column_name = 'hidden_at'
);
PREPARE tripit_statement FROM @tripit_ddl;
EXECUTE tripit_statement;
DEALLOCATE PREPARE tripit_statement;
