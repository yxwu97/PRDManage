-- Abort before permanent DDL if a source key has lost its matching document.
-- A scalar subquery must return one row. A mismatch adds a second row (MySQL 1242).
SELECT (
    SELECT 0
    UNION ALL
    SELECT 1 WHERE EXISTS (
        SELECT 1 FROM t_presales_oa_source o
        LEFT JOIN t_presales_support s ON s.id=o.support_id
        WHERE s.id IS NULL OR NOT (s.workflow_type <=> o.workflow_type)
    )
) AS verified_source_identity;

ALTER TABLE t_presales_support
    ADD COLUMN legacy_expected_completion_date DATE NULL COMMENT '切换前售前和售后来源单旧预计日，仅供历史追溯';
ALTER TABLE t_review_oa_fact
    ADD COLUMN expected_state VARCHAR(16) NULL COMMENT '售前和售后预计日期采信状态，空表示旧事实或其他流程',
    ADD CONSTRAINT ck_review_oa_expected_state CHECK (
        expected_state IS NULL OR (workflow_type IN ('SER01','SER02')
        AND expected_state IN ('VALUE','CLEARED','MISSING','CARRIED','INVALID')));
ALTER TABLE t_review_cutover
    ADD COLUMN expected_from_month DATE NULL COMMENT '按 OA 预计日期考核的起始月，由首次正常启动登记',
    ADD CONSTRAINT ck_review_expected_month CHECK (expected_from_month IS NULL OR DAYOFMONTH(expected_from_month)=1);

UPDATE t_presales_support s
JOIN t_presales_oa_source o ON o.support_id=s.id AND o.workflow_type=s.workflow_type
SET s.legacy_expected_completion_date=s.expected_completion_date,
    s.expected_completion_date=NULL, s.version=s.version+1, s.update_time=UTC_TIMESTAMP(3)
WHERE s.workflow_type IN ('SER01','SER02') AND s.expected_completion_date IS NOT NULL;
