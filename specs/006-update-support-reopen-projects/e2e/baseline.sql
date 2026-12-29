-- T003. Fresh V36 only. Run in a stop-on-error client and dump this schema
-- before V37. Restore the dump on a separate isolated instance to repeat.
-- Set @demo_hash to a temporary bcrypt in this session for browser testing.
-- Without a hash the synthetic accounts cannot authenticate. This enables
-- T095 migration controls, isolated from browser result sets and run numbers.
SET NAMES utf8mb4;
SET @check006=IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437
 AND (SELECT COUNT(*) FROM t_user)=1 AND NOT EXISTS(SELECT 1 FROM t_review_period)
 AND NOT EXISTS(SELECT 1 FROM t_presales_support) AND NOT EXISTS(SELECT 1 FROM t_issue)
 AND NOT EXISTS(SELECT 1 FROM t_rd_project)
 AND EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='t_review_member' AND column_name='in_roster')
 AND NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='t_review_oa_fact' AND column_name='expected_state')
 AND (@demo_hash IS NULL OR LENGTH(@demo_hash)=60),'SELECT 1','SIGNAL NOT_FIXTURE_006');
PREPARE verify006 FROM @check006;
EXECUTE verify006;
DEALLOCATE PREPARE verify006;
START TRANSACTION;
SELECT id INTO @dep FROM t_department WHERE dept_no='ROOT';
-- Seed departments inherit COLLABORATOR. Keep the viewer and denied identity independent.
INSERT INTO t_department(dept_no,name,status,create_time,update_time)
 VALUES ('ISO006','隔离验收部','ACTIVE','2026-09-01','2026-09-01');
SET @ops=LAST_INSERT_ID();
SET @ts='2026-10-01', @hash=COALESCE(@demo_hash,'!no-login');
INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time) VALUES
 (991000,'e2eadmin','验收管理员',@dep,'ACTIVE',1,@hash,@ts,@ts),
 (991001,'e2eself','验收甲',@dep,'ACTIVE',0,@hash,@ts,@ts),
 (991002,'e2eother','验收乙',@dep,'ACTIVE',0,@hash,@ts,@ts),
 (991003,'e2eview','验收只读',@ops,'ACTIVE',0,@hash,@ts,@ts),
 (991004,'e2enone','验收无权',@ops,'ACTIVE',0,@hash,@ts,@ts);
INSERT INTO t_role(role_code,name,role_source,status,create_time,update_time) VALUES
 ('VIEW006','验收只读','CUSTOM','ACTIVE',@ts,@ts);
INSERT INTO t_user_role(user_id,role_id,create_time)
 SELECT u.id,r.id,@ts FROM t_user u JOIN t_role r ON r.role_code=CASE u.id
 WHEN 991000 THEN 'SYS_ADMIN' WHEN 991003 THEN 'VIEW006' ELSE 'RD_ENGINEER' END
 WHERE u.id BETWEEN 991000 AND 991003;
INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
 SELECT v.id,p.module_code,p.permission_kind,p.permission_code,@ts
 FROM t_role_permission p JOIN t_role r ON p.role_id=r.id JOIN t_role v ON v.role_code='VIEW006'
 WHERE r.role_code='SYS_ADMIN' AND p.module_code IN ('ISSUE','PRESALES_SUPPORT','RD_PROJECT')
 AND p.permission_code IN ('VISIBLE','VIEW');
INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
 SELECT DISTINCT v.id,p.module_code,'ALL',@ts,@ts FROM t_role_permission p
 JOIN t_role v ON p.role_id=v.id AND v.role_code='VIEW006';
UPDATE t_role_data_scope s JOIN t_role r ON r.id=s.role_id SET s.scope_code='ALL'
 WHERE r.role_code='RD_ENGINEER' AND s.module_code IN ('ISSUE','PRESALES_SUPPORT','RD_PROJECT');
INSERT INTO t_role(role_code,name,role_source,status,create_time,update_time) VALUES
 ('NONE006','验收未授权','CUSTOM','ACTIVE',@ts,@ts),('EDIT006','验收仅项目编辑','CUSTOM','ACTIVE',@ts,@ts);
INSERT INTO t_user_role(user_id,role_id,create_time) SELECT 991004,id,@ts FROM t_role WHERE role_code='NONE006';
INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
 SELECT v.id,p.module_code,p.permission_kind,p.permission_code,@ts
 FROM t_role_permission p JOIN t_role r ON p.role_id=r.id JOIN t_role v ON v.role_code='EDIT006'
 WHERE r.role_code='SYS_ADMIN' AND p.module_code IN ('RD_PROJECT','RD_TASK')
 AND (p.permission_code IN ('VISIBLE','VIEW') OR (p.permission_code='EDIT' AND p.module_code='RD_PROJECT'));
INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
 SELECT DISTINCT v.id,p.module_code,'ALL',@ts,@ts FROM t_role_permission p
 JOIN t_role v ON p.role_id=v.id WHERE v.role_code='EDIT006';
INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
 SELECT 991005,'e2eedit','验收仅项目编辑',department_id,'ACTIVE',0,password_hash,@ts,@ts FROM t_user WHERE id=991003;
INSERT INTO t_user_role(user_id,role_id,create_time) SELECT 991005,id,@ts FROM t_role WHERE role_code='EDIT006';
INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
 VALUES (991001,'2026-11-01',-101,1,991000,@ts),(991002,'2026-11-01',-103,1,991000,@ts);
INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,employment_status,hire_date,
 departure_date,is_system_admin,verified,observed_at)
 SELECT id,'2026-11-01',department_id,display_name,employment_status,hire_date,departure_date,is_system_admin,TRUE,@ts
 FROM t_user WHERE id BETWEEN 991000 AND 991004;
INSERT INTO t_presales_support(id,workflow_type,support_no,title,status,proposed_by,proposed_on,
 expected_completion_date,requirement_html,create_time,update_time)
 VALUES (996001,'SER01','SC006-3','历史售前','RESOLVED',991001,'2026-12-01','2026-12-10','',@ts,@ts),
 (996002,'SER02','SC006-3','历史售后','RESOLVED',991001,'2026-12-01','2026-12-10','',@ts,@ts),
 (996003,'SER01','MAN006','手工售前','IN_PROGRESS',991001,'2026-12-01','2026-12-10','',@ts,@ts),
 (996004,'SER02','MAN006','手工售后','IN_PROGRESS',991001,'2026-12-01','2026-12-10','',@ts,@ts),
 (996005,'SER01','HIS006','历史关闭','CLOSED',991001,'2026-11-01',NULL,'',@ts,@ts);
UPDATE t_presales_support SET closed_by=991000,closed_on='2026-11-30' WHERE id=996005;
INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time)
 SELECT id,'OWNER',991001,@ts FROM t_presales_support;
INSERT INTO t_presales_support_participant(support_id,role,user_id,create_time) VALUES (996002,'OWNER',991002,@ts);
INSERT INTO t_presales_oa_source(support_id,workflow_type,danh,raw_rows,synced_at,content_hash,applied_values,mapping_values)
 SELECT id,workflow_type,support_no,JSON_ARRAY(JSON_OBJECT('DANH',support_no,'SHENQRQ',proposed_on)),@ts,
 SHA2(title,256),JSON_OBJECT('title',title,'requirementHtml',''),
 JSON_OBJECT('proposedBy',CAST(proposed_by AS CHAR),'proposedOn',proposed_on,'ownerIds',CAST(IF(id=996002,'["991001","991002"]','["991001"]') AS JSON),
   'historicalClosed',CAST(IF(id=996005,'true','false') AS JSON),'expectedDate',expected_completion_date)
 FROM t_presales_support WHERE id IN (996001,996002,996005);
INSERT INTO t_issue(id,issue_no,title,type,status,proposed_by,proposed_on,problem_html,create_time,update_time)
 VALUES (996011,'REQ006','普通需求','REQUIREMENT','UNASSIGNED',991001,'2026-12-01','',@ts,@ts),
 (996012,'BUG006','普通缺陷','BUG','UNASSIGNED',991001,'2026-12-01','',@ts,@ts);
INSERT INTO t_rd_project(id,project_no,name,parent_id,manager_id,project_type,development_type,project_size,status,
 start_date,actual_end_date,create_time,update_time)
 VALUES (996101,'P006-1','可重开',NULL,991001,'SOFTWARE','ITERATION','SMALL','CLOSED',@ts,'2026-11-01',@ts,@ts),
 (996102,'P006-2','完成上级',NULL,991001,'SOFTWARE','ITERATION','SMALL','CLOSED',@ts,'2026-11-01',@ts,@ts),
 (996103,'P006-3','完成子级',996102,991001,'SOFTWARE','ITERATION','SMALL','CLOSED',@ts,'2026-11-01',@ts,@ts),
 (996104,'P006-4','归档上级',NULL,991001,'SOFTWARE','ITERATION','SMALL','CLOSED',@ts,'2026-11-01',@ts,@ts),
 (996105,'P006-5','继承归档',996104,991001,'SOFTWARE','ITERATION','SMALL','CLOSED',@ts,'2026-11-01',@ts,@ts),
 (996106,'P006-6','开发中',NULL,991001,'SOFTWARE','ITERATION','SMALL','IN_PROGRESS',@ts,NULL,@ts,@ts);
UPDATE t_rd_project SET archived_at='2026-11-02',archived_by=991000 WHERE id=996104;
INSERT INTO t_rd_project_member(project_id,user_id,create_time,update_time) VALUES (996101,991001,@ts,@ts);
INSERT INTO t_rd_task(id,project_id,task_no,name,status,planned_end_date,actual_end_date,create_time,update_time)
 VALUES (996110,996101,'T006','历史任务','COMPLETED','2026-10-28','2026-10-28',@ts,@ts);
INSERT INTO t_review_period(month,state,cutoff_date,revision) VALUES ('2026-11-01','FROZEN','2026-11-30',1);
INSERT INTO t_review_member(month,user_id,role_id,department_id,display_name,scope_kind)
 VALUES ('2026-11-01',991001,-101,@dep,'验收甲','SELF');
INSERT INTO t_review_sheet(month,user_id,role_id,revision,state,total,self_confirmation,approval)
 VALUES ('2026-11-01',991001,-101,1,'FROZEN',100,'验收确认','验收批准');

-- T095. The same OA number in three unaffected flows must keep each
-- distinct date, identity, content hash and nonzero business version.
SET @migration006=(@demo_hash IS NULL);
INSERT INTO t_presales_support(id,workflow_type,support_no,title,status,proposed_by,proposed_on,
 required_completion_date,expected_completion_date,actual_completion_date,version,requirement_html,create_time,update_time)
 SELECT id,flow,'KEEP006',flow,'RESOLVED',991001,'2026-11-01','2026-11-16',planned,'2026-11-14',ver,'',@ts,@ts
 FROM (SELECT 996006 id,'COM04' flow,'2026-11-12' planned,4 ver
       UNION ALL SELECT 996007,'BSAL05','2026-11-13',5) controls WHERE @migration006;
INSERT INTO t_presales_oa_source(support_id,workflow_type,danh,raw_rows,synced_at,content_hash,applied_values,mapping_values)
 SELECT id,workflow_type,support_no,JSON_ARRAY(JSON_OBJECT('DANH',support_no,
   IF(workflow_type='COM04','JIHUAWCRQ','JIHRJDZRQ'),expected_completion_date)),@ts,
   SHA2(CONCAT(workflow_type,':KEEP006'),256),JSON_OBJECT('title',title),JSON_OBJECT('expectedDate',expected_completion_date)
 FROM t_presales_support WHERE @migration006 AND id IN (996006,996007);
INSERT INTO t_issue(id,issue_no,title,type,status,proposed_by,proposed_on,required_completion_date,
 expected_completion_date,actual_completion_date,version,problem_html,create_time,update_time)
 SELECT 996013,'OPS006','历史运维','BUG','RESOLVED',991001,'2026-11-01','2026-11-16',
   '2026-11-14','2026-11-14',6,'',@ts,@ts WHERE @migration006;
INSERT INTO t_issue_oa_source(issue_id,danh,raw_rows,synced_at,content_hash,applied_values,mapping_values,mapping_version)
 SELECT 996013,'KEEP006',JSON_ARRAY(JSON_OBJECT('DANH','KEEP006','YUJWCRQ','2026-11-14')),
   @ts,SHA2('BSCM04:KEEP006',256),JSON_OBJECT('title','历史运维'),JSON_OBJECT('expectedDate','2026-11-14'),6
 WHERE @migration006;

-- The frozen November sheet predates the new rule. Preserve its original
-- application-plus-seven basis and the observation's exact fact reference.
INSERT INTO t_presales_oa_sync_run(id,started_by,config_snapshot,status,stage,started_at,finished_at,
 raw_row_count,total_count,created_count,workflow_type)
 SELECT 1,991000,JSON_OBJECT(),'SUCCEEDED','DONE','2026-11-07 03:00:00','2026-11-07 03:00:02',
   1,1,1,'SER01' WHERE @migration006;
INSERT INTO t_review_oa_fact(id,workflow_type,danh,source_id,run_id,observed_at,node_name,applied_on,
 plan_on,completed_at,completion_field,digest,quality,owner_ids,source_title)
 SELECT 996021,'SER01','HIS006',996005,1,'2026-11-07 03:00:01','06任务关闭','2026-11-01',
   '2026-11-08','2026-11-07 02:00:00','TJRQ05D',SHA2('SER01:HIS006:V36',256),'DONE',JSON_ARRAY(991001),'历史关闭'
 WHERE @migration006;
INSERT INTO t_review_observation(workflow_type,run_id,danh,fact_id)
 SELECT 'SER01',1,'HIS006',996021 WHERE @migration006;
COMMIT;
