-- 005 T057. Disposable 005 fixture after first publication, with the refresh worker stopped.
-- Only these two synthetic leads lose the 003 departmental read grant. Keep the roster intact.
SET @access005=IF(DATABASE()='prdmanage_review_e2e7' AND @@port=23437
 AND (SELECT COUNT(*) FROM t_user WHERE id IN (993001,993002) AND user_no=CONCAT('adjust',id-993000))=2
 AND (SELECT COUNT(*) FROM t_review_observation WHERE run_id=994201)=170
 AND EXISTS(SELECT 1 FROM t_review_period WHERE month='2026-12-01' AND revision>0)
 AND EXISTS(SELECT 1 FROM t_review_assignment WHERE user_id=993006 AND effective_month='2026-12-01')
 AND NOT EXISTS(SELECT 1 FROM t_role WHERE id=994012),'SELECT 1','SIGNAL NOT_ACCESS_005');
PREPARE verifyAccess FROM @access005;
EXECUTE verifyAccess;
DEALLOCATE PREPARE verifyAccess;

START TRANSACTION;
INSERT INTO t_role(id,role_code,name,role_source,status,create_time,update_time)
 VALUES (994012,'IT005_SELF','仅看本人月表','CUSTOM','ACTIVE',UTC_TIMESTAMP(),UTC_TIMESTAMP());
INSERT INTO t_role_permission(role_id,module_code,permission_kind,permission_code,create_time)
 VALUES (994012,'PERFORMANCE','ACTION','VIEW',UTC_TIMESTAMP());
INSERT INTO t_role_data_scope(role_id,module_code,scope_code,create_time,update_time)
 VALUES (994012,'PERFORMANCE','SELF',UTC_TIMESTAMP(),UTC_TIMESTAMP());
DELETE FROM t_user_role WHERE user_id IN (993001,993002);
INSERT INTO t_user_role(user_id,role_id,create_time)
 VALUES (993001,994012,UTC_TIMESTAMP()),(993002,994012,UTC_TIMESTAMP());
COMMIT;
