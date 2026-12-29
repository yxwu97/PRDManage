-- T033/T039. Isolated, stopped V38 browser fixture only. Use a stop-on-error
-- client after 006 baseline, 007 seed, 006 review-dates (@variant='matrix').
-- Keep the temporary @demo_hash in the same session. Never update existing users.
SET NAMES utf8mb4;
SET @check_leaders007=IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437
 AND @variant='matrix' AND LENGTH(@demo_hash)=60
 AND EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
   AND table_name='t_review_cutover' AND column_name='scoring_from_month')
 AND EXISTS(SELECT 1 FROM t_review_cutover WHERE state='ACTIVE' AND archive_batch='sample006'
   AND scoring_from_month IS NULL)
 AND (SELECT COUNT(*) FROM t_review_period)=1
 AND EXISTS(SELECT 1 FROM t_review_period WHERE month='2026-11-01' AND state='FROZEN')
 AND EXISTS(SELECT 1 FROM t_user WHERE user_no='e2eadmin' AND id=991000 AND password_hash=@demo_hash)
 AND EXISTS(SELECT 1 FROM t_department WHERE dept_no='ISO006')
 AND (SELECT COUNT(*) FROM t_review_assignment WHERE user_id BETWEEN 994001 AND 994167
   AND effective_month='2026-12-01')=167
 AND (SELECT COUNT(*) FROM t_review_observation WHERE danh='M006-1')=2
 AND NOT EXISTS(SELECT 1 FROM t_user WHERE id BETWEEN 995701 AND 995708)
 AND NOT EXISTS(SELECT 1 FROM t_role WHERE role_code LIKE 'AUDIT007%'),
 'SELECT 1','SIGNAL NOT_LEADER_FIXTURE_007');
PREPARE verify_leaders007 FROM @check_leaders007;
EXECUTE verify_leaders007;
DEALLOCATE PREPARE verify_leaders007;

START TRANSACTION;
SET @when007='2026-11-29 10:00:00';
INSERT INTO t_role(role_code,name,role_source,status,create_time,update_time)
 SELECT CONCAT('AUDIT007',n),CONCAT('隔离复核角色',n),'CUSTOM','ACTIVE',@when007,@when007
 FROM (SELECT 1 n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
       UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8) seq;
INSERT INTO t_user(id,user_no,display_name,department_id,status,is_system_admin,password_hash,create_time,update_time)
 SELECT 995700+CAST(RIGHT(r.role_code,1) AS UNSIGNED),CONCAT('lead007-',RIGHT(r.role_code,1)),
        CONCAT('隔离组长',RIGHT(r.role_code,1)),d.id,'ACTIVE',0,@demo_hash,@when007,@when007
 FROM t_role r CROSS JOIN t_department d WHERE r.role_code LIKE 'AUDIT007%' AND d.dept_no='ISO006';
INSERT INTO t_user_role(user_id,role_id,create_time)
 SELECT u.id,r.id,@when007 FROM t_user u JOIN t_role r ON r.role_code=CONCAT('AUDIT007',u.id-995700)
 WHERE u.id BETWEEN 995701 AND 995708;
INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
 SELECT r.id,p.module_code,p.permission_kind,p.permission_code,@when007
 FROM t_role_permission p JOIN t_role src ON src.id=p.role_id CROSS JOIN t_role r
 WHERE src.role_code='SYS_ADMIN' AND r.role_code LIKE 'AUDIT007%'
 AND p.module_code IN ('PERFORMANCE','ISSUE','PRESALES_SUPPORT','RD_TASK')
 AND p.permission_code IN ('VISIBLE','VIEW');

-- Each pair has a support and an R&D leader. The final pair independently
-- removes one source scope, so a restricted indicator cannot mask the other.
INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
 SELECT p.role_id,p.module_code,
 CASE WHEN u.user_id IN (995703,995704) AND p.module_code='PERFORMANCE' THEN 'SELF'
      WHEN u.user_id IN (995705,995706) AND p.module_code<>'PERFORMANCE' THEN 'SELF'
      WHEN u.user_id=995707 AND p.module_code='ISSUE' THEN 'SELF'
      WHEN u.user_id=995708 AND p.module_code='RD_TASK' THEN 'SELF'
      ELSE 'ALL' END,@when007,@when007
 FROM t_user_role u JOIN t_role_permission p ON p.role_id=u.role_id
 WHERE u.user_id BETWEEN 995701 AND 995708 AND p.permission_code='VIEW';
INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,employment_status,
 hire_date,departure_date,is_system_admin,verified,observed_at)
 SELECT id,'2026-12-01',department_id,display_name,employment_status,hire_date,departure_date,
        is_system_admin,TRUE,@when007 FROM t_user WHERE id BETWEEN 995701 AND 995708;
INSERT INTO t_review_assignment(user_id,effective_month,role_id,version,changed_by,changed_at)
 SELECT id,'2026-12-01',IF(MOD(id,2)=1,-102,-104),1,991000,@when007
 FROM t_user WHERE id BETWEEN 995701 AND 995708;
COMMIT;
