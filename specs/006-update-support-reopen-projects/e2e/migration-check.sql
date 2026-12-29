-- Run after baseline.sql and V37, before starting the web service.
-- T095: leave @demo_hash unset when loading baseline.sql to run the full
-- migration rehearsal. Browser fixtures omit the extra sources and batches.
-- The first reference must fail on V36. A failing invariant rejects the INSERT.
SET NAMES utf8mb4;
SET @migration006=(SELECT password_hash='!no-login' FROM t_user WHERE id=991000);
CREATE TEMPORARY TABLE check006 (ok BOOLEAN NOT NULL CHECK (ok=1));
INSERT INTO check006 SELECT COUNT(*)=2 FROM t_presales_support s
 JOIN t_presales_oa_source o ON o.support_id=s.id AND o.workflow_type=s.workflow_type
 WHERE s.id IN (996001,996002) AND s.expected_completion_date IS NULL
 AND o.danh='SC006-3' AND o.content_hash=SHA2(s.title,256)
 AND s.legacy_expected_completion_date='2026-12-10' AND s.version=1 AND s.proposed_on='2026-12-01';
INSERT INTO check006 SELECT COUNT(*)=2 FROM t_presales_support
 WHERE id IN (996003,996004) AND expected_completion_date='2026-12-10' AND legacy_expected_completion_date IS NULL AND version=0;
INSERT INTO check006 SELECT COUNT(*)=1 FROM t_presales_support WHERE id=996005 AND version=0 AND status='CLOSED';
INSERT INTO check006 SELECT (SELECT COUNT(*) FROM t_presales_oa_source)=3+2*@migration006
 AND COUNT(*)=2*@migration006
 FROM t_presales_support s JOIN t_presales_oa_source o ON o.support_id=s.id AND o.workflow_type=s.workflow_type
 WHERE (s.id,s.workflow_type,s.expected_completion_date,s.version) IN
 ((996006,'COM04','2026-11-12',4),(996007,'BSAL05','2026-11-13',5))
 AND o.danh='KEEP006' AND s.support_no=o.danh AND s.legacy_expected_completion_date IS NULL
 AND s.required_completion_date='2026-11-16' AND s.actual_completion_date='2026-11-14'
 AND o.content_hash=SHA2(CONCAT(s.workflow_type,':KEEP006'),256);
INSERT INTO check006 SELECT (SELECT COUNT(*) FROM t_issue WHERE id IN (996011,996012) AND version=0)=2
 AND (SELECT COUNT(*) FROM t_issue_oa_source)=@migration006 AND COUNT(*)=@migration006
 FROM t_issue i JOIN t_issue_oa_source o ON o.issue_id=i.id
 WHERE i.id=996013 AND i.issue_no='OPS006' AND o.danh='KEEP006'
 AND i.expected_completion_date='2026-11-14' AND i.required_completion_date='2026-11-16'
 AND i.actual_completion_date='2026-11-14' AND i.version=6 AND o.content_hash=SHA2('BSCM04:KEEP006',256);
INSERT INTO check006 SELECT COUNT(*)=1 FROM t_review_cutover WHERE id=1 AND state='DISABLED' AND expected_from_month IS NULL AND version=0;
INSERT INTO check006 SELECT COUNT(*)=1 FROM t_review_sheet
 WHERE month='2026-11-01' AND user_id=991001 AND state='FROZEN' AND revision=1 AND version=0 AND rule_version='1'
 AND total=100 AND self_confirmation='验收确认' AND approval='验收批准';
INSERT INTO check006 SELECT (SELECT COUNT(*) FROM t_review_oa_fact)=@migration006
 AND (SELECT COUNT(*) FROM t_review_observation)=@migration006 AND COUNT(*)=@migration006
 FROM t_review_oa_fact f JOIN t_review_observation o
 ON o.fact_id=f.id AND o.workflow_type=f.workflow_type AND o.danh=f.danh AND o.run_id=f.run_id
 JOIN t_presales_oa_source s ON s.support_id=f.source_id AND s.danh=f.danh AND s.workflow_type=f.workflow_type
 WHERE f.id=996021 AND f.run_id=1 AND f.source_id=996005 AND f.workflow_type='SER01' AND f.danh='HIS006'
 AND f.applied_on='2026-11-01' AND f.plan_on='2026-11-08' AND f.completed_at='2026-11-07 02:00:00'
 AND f.expected_state IS NULL AND f.digest=SHA2('SER01:HIS006:V36',256);
INSERT INTO check006 SELECT COUNT(*)=37 FROM flyway_schema_history WHERE success=1;
SELECT COUNT(*) AS passed FROM check006;
DROP TEMPORARY TABLE check006;
