-- 005 v1.0.0 2026-12-24. Only after 004 live-review.sql, on a fresh browser copy.
-- Core: 991001,991002,993001,993002,993005,993006,994161. Helper 993003.
SET @fixture005 = IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437
    AND (SELECT COUNT(*) FROM t_review_observation WHERE run_id=994201)=170
    AND (SELECT COUNT(*) FROM t_user WHERE id BETWEEN 994001 AND 994161)=161
    AND NOT EXISTS(SELECT 1 FROM t_review_period WHERE month>='2026-12-01')
    AND NOT EXISTS(SELECT 1 FROM t_review_assignment WHERE user_id=994159 AND effective_month='2027-01-01')
    AND EXISTS(SELECT 1 FROM t_review_cutover WHERE state='ACTIVE' AND activation_month='2026-11-01'),
    'SELECT 1','SIGNAL NOT_FIXTURE_005');
PREPARE verify005 FROM @fixture005;
EXECUTE verify005;
DEALLOCATE PREPARE verify005;

START TRANSACTION;
UPDATE t_review_assignment SET role_id=-102
 WHERE user_id=993005 AND effective_month='2026-12-01';
INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
 VALUES (993006,'2026-12-01',-104,2,991000,'2026-11-29'),
        (994159,'2027-01-01',NULL,2,991000,'2026-12-02');
-- LIVE-001 is handled by 991001 alone. LIVE-002 stays in support after 991001 transfers.
INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
 VALUES (995002,'OWNER',993003,'2026-12-03');
UPDATE t_review_oa_fact SET owner_ids=JSON_ARRAY(991001,993003)
 WHERE run_id=994201 AND source_id=995002;
COMMIT;
