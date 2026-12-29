-- Only on a disposable copy of the 002 + 003 demo, before login. Keep the original fixture
-- for adjustments-roles.cjs, which separately tests genuine VIEW and whole-sheet rights.
-- Run with the mysql client without --force. Never apply to an application database.
SET @assert_demo=IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437
 AND (SELECT COUNT(*) FROM t_user WHERE id BETWEEN 993001 AND 993006 AND user_no=CONCAT('adjust',id-993000))=6
 AND (SELECT COUNT(*) FROM t_review_assignment WHERE user_id BETWEEN 993001 AND 993006)=7
 AND (SELECT COUNT(*) FROM t_department WHERE id=994011)=0
 AND (SELECT COUNT(*) FROM t_role WHERE id=994012)=0, 'SELECT 1','SIGNAL NOT_SCOPE_FIXTURE');
PREPARE guard FROM @assert_demo;
EXECUTE guard;
DEALLOCATE PREPARE guard;

START TRANSACTION;
-- Existing synthetic business records receive tiny local file fixtures from adjustment-scope.cjs.
INSERT INTO t_issue_oa_source(issue_id,danh,raw_rows,synced_at,content_hash,applied_values)
 VALUES(991003,'ADJ-SHARED','[]',UTC_TIMESTAMP(),REPEAT('1',64),'{}');
INSERT INTO t_file(id,storage_key,original_name,upload_purpose,media_type,size_bytes,uploaded_by,state,create_time,update_time)
 SELECT n,LPAD(n,32,'0'),'scope.txt',kind,'text/plain',6,991000,'BOUND',UTC_TIMESTAMP(),UTC_TIMESTAMP()
 FROM (SELECT 994021 n,'ISSUE_ATTACHMENT' kind UNION ALL SELECT 994022,'RD_TASK_ATTACHMENT'
       UNION ALL SELECT 994023,'PRESALES_ATTACHMENT') samples;
INSERT INTO t_issue_attachment(issue_id,file_id,purpose,create_time) VALUES(991003,994021,'ATTACHMENT',UTC_TIMESTAMP());
INSERT INTO t_rd_task_attachment(task_id,file_id,create_time) VALUES(993007,994022,UTC_TIMESTAMP());
INSERT INTO t_presales_support_attachment(support_id,file_id,purpose,create_time) VALUES(992025,994023,'ATTACHMENT',UTC_TIMESTAMP());
INSERT INTO t_department(id,parent_id,dept_no,name,status,create_time,update_time)
 SELECT 994011,id,'IT004','调整职责隔离组','ACTIVE',UTC_TIMESTAMP(),UTC_TIMESTAMP() FROM t_department WHERE dept_no='ROOT';
UPDATE t_user SET department_id=994011 WHERE id IN (993001,993002);
DELETE FROM t_user_role WHERE user_id IN (993001,993002);
INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
 VALUES (994012,'IT004_SELF','仅看本人月表','CUSTOM','ACTIVE',UTC_TIMESTAMP(),UTC_TIMESTAMP());
INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
 VALUES (994012,'PERFORMANCE','ACTION','VIEW',UTC_TIMESTAMP());
INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
 VALUES (994012,'PERFORMANCE','SELF',UTC_TIMESTAMP(),UTC_TIMESTAMP());
INSERT INTO t_user_role(user_id,role_id,create_time)
 VALUES (993001,994012,UTC_TIMESTAMP()),(993002,994012,UTC_TIMESTAMP());
COMMIT;

-- For independent negative cases restore the disposable snapshot between each run.
-- The existing 003 users include prior lead 993005, pending 993006 and both groups.
-- An optional session-local switch is useful for the same-revision revocation test.
-- Use only on an extra, verified copy. Default is the two least-privileged leaders.
START TRANSACTION;
UPDATE t_review_assignment SET role_id=-102 WHERE user_id=993005 AND effective_month='2026-12-01'
 AND @scope_case='peer';
UPDATE t_review_assignment SET role_id=-101 WHERE user_id=993001 AND effective_month='2026-11-01'
 AND @scope_case='revoke';
UPDATE t_review_assignment SET role_id=-104 WHERE user_id=993001 AND effective_month='2026-11-01'
 AND @scope_case='switch';
UPDATE t_review_sheet s JOIN t_review_period p ON s.month=p.month AND s.revision=p.revision
 SET s.self_confirmation='隔离已确认' WHERE s.month='2026-11-01' AND s.user_id=993003 AND @scope_case='signed';
UPDATE t_review_period SET state='FROZEN' WHERE month='2026-11-01' AND @scope_case='frozen';
COMMIT;
