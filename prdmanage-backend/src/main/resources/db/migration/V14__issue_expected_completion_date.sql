ALTER TABLE t_issue
    ADD COLUMN expected_completion_date DATE NULL COMMENT '预计完成日期' AFTER required_completion_date,
    ADD INDEX idx_issue_expected_completion (status, expected_completion_date, id);

UPDATE t_issue
   SET expected_completion_date = required_completion_date
 WHERE expected_completion_date IS NULL AND required_completion_date IS NOT NULL;

UPDATE t_issue_oa_source s
  JOIN t_issue i ON i.id = s.issue_id
   SET s.mapping_values = JSON_SET(
       JSON_SET(COALESCE(s.mapping_values, JSON_OBJECT()), '$.fields',
           IF(JSON_TYPE(JSON_EXTRACT(s.mapping_values, '$.fields')) = 'OBJECT',
               JSON_EXTRACT(s.mapping_values, '$.fields'), JSON_OBJECT())),
       '$.fields.expectedCompletionDate', DATE_FORMAT(i.expected_completion_date, '%Y-%m-%d'))
 WHERE i.expected_completion_date IS NOT NULL;
