-- Run after the monthly-review.sql fixture on a separate unactivated snapshot.
-- Use the same per-run bcrypt hash. No change to the baseline 40 orders for 991001.
SET @assert_target=IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437 AND CHAR_LENGTH(@demo_hash)=60
 AND (SELECT COUNT(*) FROM t_review_period)=0 AND (SELECT COUNT(*) FROM t_user WHERE id BETWEEN 991000 AND 991002)=3
 AND (SELECT COUNT(*) FROM t_user WHERE id BETWEEN 993000 AND 993010)=0,'SELECT 1','SIGNAL NOT_FIXTURE');
PREPARE check_db FROM @assert_target;
EXECUTE check_db;
DEALLOCATE PREPARE check_db;
START TRANSACTION;
SELECT department_id INTO @dept FROM t_user WHERE id=991000;
INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
 SELECT 993000+n,CONCAT('adjust',n),IF(n IN (1,2),'同名组长',CONCAT('调整样本',n)),@dept,'ACTIVE',0,@demo_hash,'2026-09-01','2026-09-01'
 FROM (SELECT 1 n UNION SELECT 2 UNION SELECT 3 UNION SELECT 4 UNION SELECT 5 UNION SELECT 6) s;
INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,employment_status,hire_date,departure_date,is_system_admin,verified,observed_at)
 SELECT id,'2026-11-01',department_id,display_name,employment_status,hire_date,departure_date,is_system_admin,TRUE,'2026-10-31 16:00:00'
 FROM t_user WHERE id BETWEEN 993001 AND 993006;
INSERT INTO t_user_role(user_id,role_id,create_time)
 SELECT u.id,r.id,UTC_TIMESTAMP(3) FROM t_user u JOIN t_role r ON r.role_code='RD_ENGINEER' WHERE u.id BETWEEN 993001 AND 993006;
INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time) VALUES
 (993101,'ADJUST_TEST_TEAM','测试组内查看','CUSTOM','ACTIVE',NOW(),NOW()),
 (993102,'ADJUST_TEST_EVENT','测试旧经办','CUSTOM','ACTIVE',NOW(),NOW());
INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
 SELECT r.id,m.module,'ACTION','VIEW',NOW() FROM t_role r
 CROSS JOIN (SELECT 'PERFORMANCE' module UNION SELECT 'PERFORMANCE_ADJUSTMENT'
 UNION SELECT 'RD_TASK' UNION SELECT 'ISSUE' UNION SELECT 'PRESALES_SUPPORT') m WHERE r.id IN(993101,993102);
INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
 SELECT role_id,module_code,IF(role_id=993101 AND module_code IN ('PERFORMANCE','PERFORMANCE_ADJUSTMENT'),
 'DEPT_ONLY','ALL'),NOW(),NOW() FROM t_role_permission WHERE role_id IN (993101,993102);
INSERT INTO t_user_role(user_id,role_id,create_time)
 SELECT id,IF(id=993005,993102,993101),NOW() FROM t_user WHERE id BETWEEN 993001 AND 993006;
INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at) VALUES
 (993001,'2026-11-01',-102,1,991000,'2026-10-25'),(993002,'2026-11-01',-104,1,991000,'2026-10-25'),
 (993003,'2026-11-01',-101,1,991000,'2026-10-25'),(993004,'2026-11-01',-103,1,991000,'2026-10-25'),
 (993005,'2026-11-01',-102,1,991000,'2026-10-25'),(993005,'2026-12-01',-101,2,991000,'2026-11-26'),
 (993006,'2027-01-01',-104,1,991000,'2026-12-22');
INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
 VALUES (993007,991004,'ADJ-TASK','跨月共享任务','COMPLETED','2026-10-31','2026-11-02','2026-10-01',UTC_TIMESTAMP(3));
INSERT INTO t_rd_task_participant(task_id,role,user_id,create_time)
 VALUES(993007,'OWNER',993003,UTC_TIMESTAMP(3)),(993007,'OWNER',993004,UTC_TIMESTAMP(3));
INSERT INTO t_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at)
 VALUES(993021,991000,'{}','SUCCEEDED','DONE','2026-11-16','2026-11-16');
INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at,workflow_type)
 VALUES(993022,991000,'{}','SUCCEEDED','DONE','2026-11-16','2026-11-16','COM04'),
 (993023,991000,'{}','SUCCEEDED','DONE','2026-11-16','2026-11-16','BSAL05'),
 (993024,991000,'{}','SUCCEEDED','DONE','2026-11-16','2026-11-16','SER02');
INSERT INTO t_review_oa_fact(workflow_type,danh,source_id,run_id,observed_at,node_name,plan_on,completed_at,completion_field,digest,quality,owner_ids,source_title)
 SELECT flow,'ADJ-SHARED',IF(flow='BSCM04',991003,992025),
 CASE flow WHEN 'BSCM04' THEN 993021 WHEN 'COM04' THEN 993022 WHEN 'BSAL05' THEN 993023 WHEN 'SER02' THEN 993024 ELSE 991007 END,'2026-11-16',node,'2026-11-11','2026-11-15',field_code,
 'fixture2','DONE',JSON_ARRAY(993003,993004),'共享支持单'
 FROM (SELECT 'COM04' flow,'03检查确认' node,'TJRQ02' field_code UNION SELECT 'BSAL05','07软件归档','TJRQ06'
 UNION SELECT 'SER01','06任务关闭','TJRQ05D' UNION SELECT 'SER02','08任务关闭审批','TJRQ05'
 UNION SELECT 'BSCM04','05归档确认','SJWCRQ') f;
INSERT INTO t_review_observation SELECT workflow_type,run_id,danh,id FROM t_review_oa_fact WHERE danh='ADJ-SHARED';
COMMIT;
-- Register manual events through the two real entry points after the first calculation.
-- Data scope and role variations are tested separately. Never grant global access to the shared fixture role.
