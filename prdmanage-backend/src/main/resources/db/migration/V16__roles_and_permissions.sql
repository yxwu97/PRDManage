CREATE TABLE t_role (
    id BIGINT NOT NULL AUTO_INCREMENT,
    role_code VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    role_source VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    description TEXT,
    sort_order INT NOT NULL DEFAULT 0,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_role_code (role_code),
    KEY ix_role_status_sort (status, sort_order, id),
    CONSTRAINT ck_role_source CHECK (role_source IN ('BUILTIN', 'CUSTOM')),
    CONSTRAINT ck_role_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_user_role (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (user_id, role_id),
    KEY ix_user_role_role (role_id, user_id),
    CONSTRAINT fk_user_role_user FOREIGN KEY (user_id) REFERENCES t_user (id),
    CONSTRAINT fk_user_role_role FOREIGN KEY (role_id) REFERENCES t_role (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_department_role (
    department_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (department_id, role_id),
    KEY ix_department_role_role (role_id, department_id),
    CONSTRAINT fk_department_role_department FOREIGN KEY (department_id) REFERENCES t_department (id),
    CONSTRAINT fk_department_role_role FOREIGN KEY (role_id) REFERENCES t_role (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_role_permission (
    role_id BIGINT NOT NULL,
    module_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    permission_kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    permission_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (role_id, module_code, permission_kind, permission_code),
    CONSTRAINT fk_role_permission_role FOREIGN KEY (role_id) REFERENCES t_role (id) ON DELETE CASCADE,
    CONSTRAINT ck_role_permission_kind CHECK (permission_kind IN ('MENU', 'ACTION'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_role_data_scope (
    role_id BIGINT NOT NULL,
    module_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scope_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scope_config JSON,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (role_id, module_code),
    CONSTRAINT fk_role_data_scope_role FOREIGN KEY (role_id) REFERENCES t_role (id) ON DELETE CASCADE,
    CONSTRAINT ck_role_data_scope CHECK (
        scope_code IN ('ALL', 'DEPT_AND_SUB', 'DEPT_ONLY', 'PARTICIPATED', 'SELF', 'NOT_APPLICABLE')
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

START TRANSACTION;

INSERT INTO t_role (role_code, name, role_source, description, sort_order, status, create_time, update_time)
VALUES ('SYS_ADMIN', '系统管理员', 'BUILTIN', '维护系统配置和授权', 10, 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
       ('RD_ENGINEER', '研发工程师', 'BUILTIN', '参与研发协作及月度绩效考核', 20, 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
       ('COLLABORATOR', '协作员', 'BUILTIN', '参与日常工作与业务协作', 30, 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

INSERT INTO t_user_role (user_id, role_id, create_time)
SELECT u.id, r.id, UTC_TIMESTAMP(3)
FROM t_user u JOIN t_role r ON r.role_code = IF(u.is_system_admin, 'SYS_ADMIN', 'COLLABORATOR');

INSERT INTO t_department_role (department_id, role_id, create_time)
SELECT d.id, r.id, UTC_TIMESTAMP(3)
FROM t_department d JOIN t_role r ON r.role_code = 'COLLABORATOR'
WHERE d.dept_no = 'ROOT';

-- Module and action codes mirror PermissionCatalog. Existing collaboration remains available after upgrade.
INSERT INTO t_role_permission (role_id, module_code, permission_kind, permission_code, create_time)
WITH modules AS (
    SELECT 'WORKBENCH' AS code, '' AS writes UNION ALL SELECT 'COCKPIT', ''
    UNION ALL SELECT 'ANALYTICS', '' UNION ALL SELECT 'PERFORMANCE', 'EXPORT'
    UNION ALL SELECT 'RD_PROJECT', 'CREATE,EDIT,DELETE,EXPORT'
    UNION ALL SELECT 'RD_TASK', 'CREATE,EDIT,EXPORT'
    UNION ALL SELECT 'ISSUE', 'CREATE,EDIT,EXPORT'
    UNION ALL SELECT 'PRESALES_SUPPORT', 'CREATE,EDIT,EXPORT'
    UNION ALL SELECT 'INTEGRATION_PROJECT', 'CREATE,EDIT,DELETE,EXPORT'
    UNION ALL SELECT 'INTEGRATION_TASK', 'CREATE,EDIT'
    UNION ALL SELECT 'PRODUCT', 'CREATE,EDIT,EXPORT'
    UNION ALL SELECT 'DEVICE_MODEL', 'CREATE,EDIT,DELETE,EXPORT'
    UNION ALL SELECT 'DOCUMENT', 'CREATE,EDIT'
    UNION ALL SELECT 'COMMENT', 'CREATE,EDIT,DELETE'
), permissions AS (
    SELECT 'MENU' AS kind, 'VISIBLE' AS code UNION ALL SELECT 'ACTION', 'VIEW'
    UNION ALL SELECT 'ACTION', 'CREATE' UNION ALL SELECT 'ACTION', 'EDIT'
    UNION ALL SELECT 'ACTION', 'DELETE' UNION ALL SELECT 'ACTION', 'EXPORT'
)
SELECT r.id, m.code, p.kind, p.code, UTC_TIMESTAMP(3)
FROM t_role r CROSS JOIN modules m CROSS JOIN permissions p
WHERE (r.role_code = 'SYS_ADMIN'
       OR (m.code <> 'COCKPIT' AND (m.code <> 'PERFORMANCE' OR r.role_code = 'RD_ENGINEER')))
  AND (p.code IN ('VISIBLE', 'VIEW') OR FIND_IN_SET(p.code, m.writes));

INSERT INTO t_role_data_scope (role_id, module_code, scope_code, create_time, update_time)
SELECT role_id, module_code,
    CASE WHEN module_code IN ('WORKBENCH', 'COCKPIT', 'ANALYTICS', 'DOCUMENT', 'COMMENT')
         THEN 'NOT_APPLICABLE' ELSE 'ALL' END,
    UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM t_role_permission WHERE permission_kind = 'ACTION' AND permission_code = 'VIEW';

COMMIT;
