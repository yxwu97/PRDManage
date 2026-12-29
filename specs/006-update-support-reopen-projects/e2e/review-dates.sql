-- T032. Stop the browser application first. Use the isolated 006 V37 copy of baseline.sql.
-- Launch with --prdmanage.review.grants=991000:CALCULATE --prdmanage.review.valid-tasks-from=2026-12
-- Use Shanghai December 2026, after the 17th. Seed after the missing-date OA run on both SC006-3 records.
-- Restore the pre-seed dump between independent scenarios. Optional @variant='disabled'|'signed'|'approved'.
-- T092: fresh V37 baseline, no web service or previous SER observations. SET @variant='matrix';
-- source this file, launch the application as above and run node review-dates.cjs --matrix.
-- A signed/approved variant must start from a provisioned original-rule revision, without active web traffic.
SET NAMES utf8mb4;
SET @variant=COALESCE(@variant,'active');
SET @ok006=IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437
 AND EXISTS(SELECT 1 FROM t_user WHERE id=991000 AND user_no='e2eadmin')
 AND (SELECT COUNT(*) FROM t_presales_support WHERE id IN(996001,996002) AND legacy_expected_completion_date='2026-12-10')=2
 AND (@variant<>'matrix' OR NOT EXISTS(SELECT 1 FROM t_review_observation WHERE workflow_type IN ('SER01','SER02')))
 AND ((@variant IN ('active','disabled','matrix') AND NOT EXISTS(SELECT 1 FROM t_user WHERE id BETWEEN 994001 AND 994167)
  AND NOT EXISTS(SELECT 1 FROM t_review_period WHERE month='2026-12-01'))
 OR (@variant IN ('signed','approved') AND EXISTS(SELECT 1 FROM t_review_period
   WHERE month='2026-12-01' AND rule_version IN ('1','2') AND revision>0))),
 'SELECT 1','SIGNAL NOT_REVIEW_FIXTURE_006');
PREPARE verify006 FROM @ok006;
EXECUTE verify006;
DEALLOCATE PREPARE verify006;
START TRANSACTION;
SET @seed006=@variant IN ('active','disabled','matrix');
SELECT department_id INTO @dept006 FROM t_user WHERE id=991001;
INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
 WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<167)
 SELECT 994000+n,CONCAT('dates006-',n),CONCAT('日期样本',LPAD(n,3,'0')),@dept006,'ACTIVE',0,'!no-login',
        '2026-11-20','2026-11-20' FROM seq WHERE @seed006;
INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,employment_status,hire_date,
 departure_date,is_system_admin,verified,observed_at)
 SELECT id,'2026-12-01',department_id,display_name,employment_status,hire_date,departure_date,is_system_admin,TRUE,'2026-11-30 10:00:00'
 FROM t_user WHERE @seed006 AND id BETWEEN 994001 AND 994167;
INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
 SELECT id,'2026-12-01',CASE WHEN id=994166 THEN -102 WHEN id=994167 THEN -104 WHEN id<=994003 OR MOD(id,2)=0 THEN -101 ELSE -103 END,
        1,991000,'2026-11-28' FROM t_user WHERE @seed006 AND id BETWEEN 994001 AND 994167;

-- Each legacy fact was late under SHENQRQ + 7. No trusted OA date or new expected_state.
-- The two co-owners are members of the same group. Controllers must deduplicate for the lead.
SET @matrix006=@variant='matrix';
INSERT INTO t_presales_support(id,workflow_type,support_no,title,status,proposed_by,proposed_on,
 requirement_html,create_time,update_time)
 SELECT 998000+n,flow,'M006-1',CONCAT('旧单',flow),'RESOLVED',991001,'2026-12-01','','2026-12-01','2026-12-17'
 FROM (SELECT 1 n,'SER01' flow UNION ALL SELECT 2,'SER02') f WHERE @matrix006;
INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
 SELECT support_id,'OWNER',user_id,'2026-12-17' FROM
 (SELECT 998001 support_id,991001 user_id UNION ALL SELECT 998001,994001
  UNION ALL SELECT 998002,991002 UNION ALL SELECT 998002,994005) p WHERE @matrix006;
INSERT INTO t_presales_oa_sync_run(started_by,config_snapshot,status,stage,started_at,finished_at,total_count,workflow_type)
 SELECT 991000,'{}','SUCCEEDED','DONE','2026-12-17','2026-12-17 03:00:00',1,workflow_type
 FROM t_presales_support WHERE @matrix006 AND id IN (998001,998002);
INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,applied_on,plan_on,
 completed_at,completion_field,digest,quality,owner_ids,source_title)
 SELECT s.workflow_type,s.support_no,s.id,r.id,'2026-12-17 02:00:00',
 IF(s.id=998001,'06任务关闭','08任务关闭审批'),s.proposed_on,'2026-12-08','2026-12-17 02:00:00',
 IF(s.id=998001,'TJRQ05D','TJRQ05'),SHA2(s.title,256),'DONE',
 IF(s.id=998001,JSON_ARRAY(991001,994001),JSON_ARRAY(991002,994005)),s.title
 FROM t_presales_support s JOIN t_presales_oa_sync_run r ON r.workflow_type=s.workflow_type
 AND r.started_by=991000 AND r.finished_at='2026-12-17 03:00:00'
 WHERE @matrix006 AND s.id IN (998001,998002);
INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact
 WHERE @matrix006 AND source_id IN (998001,998002) AND danh='M006-1';
INSERT INTO t_presales_oa_source(support_id,workflow_type,danh,raw_rows,synced_at,content_hash,applied_values,mapping_values)
 SELECT source_id,workflow_type,danh,JSON_ARRAY(JSON_OBJECT('DANH',danh,'SHENQRQ',applied_on,
 'NODENAME',node_name,completion_field,'2026-12-17 10:00:00')),observed_at,digest,
 JSON_OBJECT('title',source_title,'requirementHtml',''),
 JSON_OBJECT('proposedBy','991001','proposedOn',applied_on,'ownerIds',
   IF(source_id=998001,JSON_ARRAY('991001','994001'),JSON_ARRAY('991002','994005')))
 FROM t_review_oa_fact WHERE @matrix006 AND source_id IN (998001,998002) AND danh='M006-1';

SET @seed006=@variant IN ('active','disabled');
-- 994001 has 34/35, quantity bonus 1, punctuality 5. 994002 has 20/35, quantity 1, punctuality 0.
-- 170 separate sources. The last is shared across departments. 169 is historical, 170 has the same date as the old estimate.
INSERT INTO t_presales_oa_sync_run(started_by,config_snapshot,status,stage,started_at,finished_at,total_count,workflow_type)
 SELECT 991000,'{}','SUCCEEDED','DONE','2026-12-17','2026-12-17 03:00:00',170,'SER01' WHERE @seed006;
SET @run006=LAST_INSERT_ID();
INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,expected_completion_date,
 requirement_html,create_time,update_time)
 WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<170)
 SELECT 997000+n,CONCAT('D006-',LPAD(n,3,'0')),CONCAT('时效样本',n),
        IF(n=35 OR n BETWEEN 56 AND 70,'IN_PROGRESS','RESOLVED'),991000,'2026-12-08',
        IF(n BETWEEN 35 AND 70 OR n=169,NULL,'2026-12-15'),'','2026-12-08','2026-12-17'
 FROM seq WHERE @seed006;
INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
 SELECT id,'OWNER',CASE WHEN id<=997035 THEN 994001 WHEN id<=997070 THEN 994002 ELSE 994003 END,'2026-12-17'
 FROM t_presales_support WHERE @seed006 AND id BETWEEN 997001 AND 997170;
INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
 SELECT 997170,'OWNER',991002,'2026-12-17' WHERE @seed006;
INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,applied_on,plan_on,
 expected_state,completed_at,completion_field,digest,quality,owner_ids,source_title)
 SELECT 'SER01',support_no,id,@run006,'2026-12-17 02:00:00',IF(status='RESOLVED','06任务关闭','05D工程师处理（图书）'),
        proposed_on,IF(id=997169,'2026-12-15',expected_completion_date),
        IF(id=997169,NULL,IF(expected_completion_date IS NULL,'MISSING','VALUE')),
        IF(status='RESOLVED','2026-12-15 02:00:00',NULL),'TJRQ05D',SHA2(support_no,256),
        IF(status='RESOLVED','DONE','WORKING'),
        (SELECT JSON_ARRAYAGG(p.user_id) FROM t_presales_support_participant p WHERE p.support_id=s.id AND p.role='OWNER'),title
 FROM t_presales_support s WHERE @seed006 AND id BETWEEN 997001 AND 997170;
INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact
 WHERE @seed006 AND run_id=@run006 AND workflow_type='SER01';
INSERT INTO t_presales_oa_source(support_id,workflow_type,danh,raw_rows,synced_at,content_hash,applied_values,mapping_values)
 SELECT source_id,workflow_type,danh,JSON_ARRAY(JSON_MERGE_PATCH(
   JSON_OBJECT('DANH',danh,'SHENQRQ',applied_on,'NODENAME',node_name),
   JSON_OBJECT('YUJWCRQ',IF(expected_state='VALUE',plan_on,NULL),'TJRQ05D',completed_at))),
   observed_at,digest,JSON_OBJECT('title',source_title),
   JSON_OBJECT('ownerIds',owner_ids,'expectedState',expected_state,'expectedDate',IF(expected_state='VALUE',plan_on,NULL))
 FROM t_review_oa_fact WHERE @seed006 AND run_id=@run006 AND workflow_type='SER01';
UPDATE t_review_cutover SET activation_month='2026-11-01',state='ACTIVE',archive_batch='sample006',
 check_summary=JSON_OBJECT('fixture','006'),version=version+1 WHERE id=1 AND @variant IN ('active','matrix');
UPDATE t_review_sheet s JOIN t_review_period p ON p.month=s.month AND p.revision=s.revision
 SET s.self_confirmation='隔离签字',s.approval=IF(@variant='approved','隔离批准',NULL)
 WHERE @variant IN ('signed','approved') AND s.month='2026-12-01' AND s.user_id=991001;
COMMIT;
