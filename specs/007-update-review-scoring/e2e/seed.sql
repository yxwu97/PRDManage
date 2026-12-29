-- Run in an empty, migrated V38 demonstration database with a temporary @demo_hash.
-- Load the 006 baseline with the V38 column check described in acceptance.md, then this file.
SET @safe007=IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437
 AND EXISTS(SELECT 1 FROM t_user WHERE id=991000 AND user_no='e2eadmin')
 AND EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
 AND table_name='t_review_cutover' AND column_name='scoring_from_month')
 AND (SELECT COUNT(*) FROM t_review_period)=1
 AND EXISTS(SELECT 1 FROM t_review_period WHERE month='2026-11-01' AND state='FROZEN'),'SELECT 1','SIGNAL NOT_FIXTURE_007');
PREPARE verify007 FROM @safe007;
EXECUTE verify007;
DEALLOCATE PREPARE verify007;
UPDATE t_presales_support s
JOIN t_presales_oa_source o ON o.support_id=s.id AND o.workflow_type=s.workflow_type
SET s.legacy_expected_completion_date=s.expected_completion_date,
    s.expected_completion_date=NULL, s.version=s.version+1, s.update_time=UTC_TIMESTAMP(3)
WHERE s.workflow_type IN ('SER01','SER02') AND s.expected_completion_date IS NOT NULL;
