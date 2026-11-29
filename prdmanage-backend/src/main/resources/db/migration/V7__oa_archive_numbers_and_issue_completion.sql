INSERT INTO t_number_sequence (sequence_key, prefix, next_value, update_time)
SELECT 'OA_USER', 'OA-U-', COALESCE(MAX(CAST(RIGHT(user_no, 5) AS UNSIGNED)), 0) + 1, UTC_TIMESTAMP(3)
FROM t_user
WHERE CHAR_LENGTH(user_no) = 10 AND REGEXP_LIKE(user_no, '^OA-U-[0-9]{5}$', 'c')
UNION ALL
SELECT 'OA_HARDWARE', 'OA-H-', COALESCE(MAX(CAST(RIGHT(product_no, 5) AS UNSIGNED)), 0) + 1, UTC_TIMESTAMP(3)
FROM t_product
WHERE CHAR_LENGTH(product_no) = 10 AND REGEXP_LIKE(product_no, '^OA-H-[0-9]{5}$', 'c')
UNION ALL
SELECT 'OA_PROJECT', 'OA-P-', COALESCE(MAX(CAST(RIGHT(project_no, 5) AS UNSIGNED)), 0) + 1, UTC_TIMESTAMP(3)
FROM t_integration_project
WHERE CHAR_LENGTH(project_no) = 10 AND REGEXP_LIKE(project_no, '^OA-P-[0-9]{5}$', 'c');

ALTER TABLE t_issue
    ADD COLUMN actual_completion_date DATE NULL;
