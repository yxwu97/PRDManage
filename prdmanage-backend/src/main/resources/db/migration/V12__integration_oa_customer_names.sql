ALTER TABLE t_integration_project ADD COLUMN oa_customer_names TEXT NULL AFTER name;

UPDATE t_integration_project
SET name = COALESCE(NULLIF(TRIM(REGEXP_REPLACE(name, '[|｜]', '')), ''), project_no)
WHERE name REGEXP '[|｜]';

CREATE INDEX ix_issue_proposed_update ON t_issue (proposed_on, update_time, id);
