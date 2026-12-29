-- 004 T038. After the 002 and 003 samples and isolated activation, before enabling the refresh worker.
-- Supply a temporary bcrypt @demo_hash to the same MySQL session. Stop on the first error.
SET @check_live = IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437 AND CHAR_LENGTH(@demo_hash)=60
    AND (SELECT COUNT(*) FROM t_user WHERE id BETWEEN 991000 AND 991002)=3
    AND (SELECT COUNT(*) FROM t_user WHERE id BETWEEN 993001 AND 993006)=6
    AND NOT EXISTS(SELECT 1 FROM t_user WHERE id BETWEEN 994001 AND 994161)
    AND NOT EXISTS(SELECT 1 FROM t_review_period WHERE month='2026-12-01')
    AND EXISTS(SELECT 1 FROM t_review_cutover WHERE state='ACTIVE' AND activation_month='2026-11-01'),
    'SELECT 1','SIGNAL NOT_LIVE_FIXTURE');
PREPARE verify_live FROM @check_live;
EXECUTE verify_live;
DEALLOCATE PREPARE verify_live;

START TRANSACTION;
SELECT department_id INTO @dept FROM t_user WHERE id=991000;
INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
 WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<161)
 SELECT 994000+n,CONCAT('live',n),CONCAT('核算样本',n),@dept,'ACTIVE',0,@demo_hash,'2026-11-20','2026-11-20' FROM seq;
INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,employment_status,hire_date,
    departure_date,is_system_admin,verified,observed_at)
 SELECT id,'2026-12-01',department_id,display_name,employment_status,hire_date,departure_date,is_system_admin,TRUE,'2026-11-30 10:00:00'
 FROM t_user WHERE id BETWEEN 994001 AND 994161;
INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
 SELECT id,'2026-12-01',IF(MOD(id,2)=0,-101,-103),1,991000,'2026-11-28'
 FROM t_user WHERE id BETWEEN 994001 AND 994160;

INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at,total_count,workflow_type)
 VALUES(994201,991000,'{}','SUCCEEDED','DONE','2026-12-03','2026-12-03 02:00:00',170,'SER01');
INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,requirement_html,create_time,update_time)
 WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<170)
 SELECT 995000+n,CONCAT('LIVE-',LPAD(n,3,0)),CONCAT('月考验收-',n),'RESOLVED',991000,
 IF(n=1,'2026-11-24','2026-11-26'),'','2026-11-24','2026-12-03' FROM seq;
INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
 SELECT id,'OWNER',991001,'2026-12-03' FROM t_presales_support WHERE id BETWEEN 995001 AND 995170;
INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,
 completed_at,completion_field,digest,quality,owner_ids,source_title)
 SELECT 'SER01',support_no,id,994201,'2026-12-03 02:00:00','06任务关闭',DATE_ADD(proposed_on,INTERVAL 7 DAY),
 '2026-12-03','TJRQ05D','live-fixture','DONE',JSON_ARRAY(991001),title
 FROM t_presales_support WHERE id BETWEEN 995001 AND 995170;
INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=994201;
INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
 VALUES(994202,991004,'LIVE-RD','研发日期更正样本','COMPLETED','2026-12-02','2026-12-03','2026-12-01','2026-12-03');
INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES(994202,'OWNER',991002,'2026-12-01');
INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,create_time,update_time)
 VALUES(994205,991004,'LIVE-DAY','跨日验收','IN_PROGRESS','2026-12-30','2026-12-01','2026-12-03');
INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES(994205,'OWNER',994002,'2026-12-01');
COMMIT;

-- Apply each scenario to a clean independent copy, through the ordinary adjustment UI after publication.
-- A: set 991001 / LIVE-001 to 0.5. B: record one STANDARD/VIOLATION for 991002.
-- C: correct LIVE-RD actual to 2026-12-02. D: add/edit/remove a MANAGEMENT entry for 991001.
-- E: keep 991001 READY and sign/approve only on a separate copy after the Shanghai month boundary.
-- 991000 has RATING, FEEDBACK and APPROVAL. 991001 has SELF_CONFIRMATION. 991002 has none of those.
