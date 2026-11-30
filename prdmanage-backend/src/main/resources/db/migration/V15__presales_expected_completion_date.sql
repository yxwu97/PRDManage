ALTER TABLE t_presales_support
    ADD COLUMN expected_completion_date DATE NULL COMMENT '预计完成日期' AFTER required_completion_date,
    ADD INDEX ix_presales_expected_completion (status, expected_completion_date, id);

UPDATE t_presales_support
   SET expected_completion_date = required_completion_date
 WHERE expected_completion_date IS NULL AND required_completion_date IS NOT NULL;
