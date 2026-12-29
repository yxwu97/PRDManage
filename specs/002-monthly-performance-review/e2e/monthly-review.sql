-- T059. Run only on a fresh dedicated prdmanage_review_e2e7 schema via a client that stops at first error.
-- @demo_hash must be provided in this session as a bcrypt hash of a fresh disposable test credential.
SET @assert_fixture=IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437
    AND (SELECT COUNT(*) FROM t_user)=1 AND (SELECT COUNT(*) FROM t_review_period)=0
    AND CHAR_LENGTH(@demo_hash)=60, 'SELECT 1', 'SIGNAL NOT_FIXTURE');
PREPARE verify_target FROM @assert_fixture;
EXECUTE verify_target;
DEALLOCATE PREPARE verify_target;
START TRANSACTION;
SELECT id INTO @dep FROM t_department WHERE dept_no='ROOT';
INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time) VALUES
 (991000,'e2eadmin','验收管理员',@dep,'ACTIVE',1,@demo_hash,'2026-09-01','2026-09-01'),
 (991001,'e2eself','验收甲',@dep,'ACTIVE',0,@demo_hash,'2026-09-01','2026-09-01'),
 (991002,'e2eother','验收乙',@dep,'ACTIVE',0,@demo_hash,'2026-09-01','2026-09-01');
INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,employment_status,hire_date,departure_date,is_system_admin,verified,observed_at)
 SELECT id,'2026-11-01',department_id,display_name,employment_status,hire_date,departure_date,is_system_admin,TRUE,'2026-10-31 16:00:00' FROM t_user WHERE id BETWEEN 991000 AND 991002;
INSERT INTO t_user_role(user_id,role_id,create_time)
 SELECT u.id,r.id,UTC_TIMESTAMP(3) FROM t_user u JOIN t_role r ON r.role_code=IF(u.id=991000,'SYS_ADMIN','RD_ENGINEER') WHERE u.id BETWEEN 991000 AND 991002;
UPDATE t_role_data_scope SET scope_code='SELF' WHERE role_id IN (SELECT id FROM t_role WHERE role_code<>'SYS_ADMIN') AND module_code IN ('PRESALES_SUPPORT','PERFORMANCE');
INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
VALUES (991001,'2026-11-01',-101,1,991000,'2026-10-25'),(991002,'2026-11-01',-103,1,991000,'2026-10-25');
INSERT INTO t_issue(id,issue_no,title,type,status,proposed_by,proposed_on,expected_completion_date,actual_completion_date,problem_html,create_time,update_time)
VALUES (991003,'HIS-ISSUE','归档工单','REQUIREMENT','RESOLVED',991001,'2026-10-01','2026-10-05','2026-10-07','','2026-10-01',UTC_TIMESTAMP(3));
INSERT INTO t_issue_participant(issue_id,role,user_id,create_time) VALUES (991003,'OWNER',991001,UTC_TIMESTAMP(3));
INSERT INTO t_rd_project(id,project_no,name,manager_id,project_type,development_type,project_size,status,create_time,update_time)
VALUES (991004,'HIS-PRJ','归档项目',991001,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS','2026-10-01',UTC_TIMESTAMP(3));
INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
VALUES (991005,991004,'HIS-TASK','归档任务','COMPLETED','2026-10-05','2026-10-09','2026-10-01',UTC_TIMESTAMP(3));
INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time) VALUES (991005,'OWNER',991001,UTC_TIMESTAMP(3));
INSERT INTO t_performance_adjustment(id,user_id,assessment_month,module_type,business_id,adjustment_score,description,adjusted_by,adjusted_on,create_time,update_time)
VALUES (991006,991001,'202610','ISSUE',991003,2.0,'历史调整',991000,'2026-10-08',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3));
INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at,total_count,workflow_type)
VALUES(991007,991000,'{}','SUCCEEDED','DONE','2026-11-16','2026-11-16',40,'SER01');
INSERT INTO t_presales_support(id,support_no,title,status,proposed_by,proposed_on,requirement_html,create_time,update_time)
 WITH RECURSIVE steps(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM steps WHERE n<40)
 SELECT 992000+n,CONCAT('DEMO-',LPAD(n,2,0)),CONCAT('验收单-',LPAD(n,2,0)),'RESOLVED',991000,'2026-11-08','','2026-11-08','2026-11-16' FROM steps;
INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
 SELECT id,'OWNER',IF(id<=992023,991001,991002),'2026-11-16' FROM t_presales_support;
INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,completed_at,completion_field,digest,quality,owner_ids,source_title)
 SELECT 'SER01',support_no,id,991007,'2026-11-16','06任务关闭',CASE id WHEN 992001 THEN '2026-11-14' WHEN 992002 THEN '2026-11-13' ELSE '2026-11-15' END,
 '2026-11-15','TJRQ05D','fixture','DONE',JSON_ARRAY(991001),title FROM t_presales_support;
INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE run_id=991007;
INSERT INTO t_review_coverage(workflow_type,run_id,cutoff_date,state,baseline_ref,checked_at)
 SELECT flow,991007,'2026-11-30','COMPLETE','synthetic-fixture',UTC_TIMESTAMP(3)
 FROM (SELECT 'COM04' flow UNION ALL SELECT 'SER01' UNION ALL SELECT 'BSAL05' UNION ALL SELECT 'BSCM04' UNION ALL SELECT 'SER02') f;
UPDATE t_review_cutover SET activation_month='2026-11-01' WHERE id=1 AND state='DISABLED';
COMMIT;
