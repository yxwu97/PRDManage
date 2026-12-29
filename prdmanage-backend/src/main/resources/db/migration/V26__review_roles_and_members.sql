CREATE TABLE t_review_role (
    id BIGINT PRIMARY KEY,
    code VARCHAR(32) COLLATE utf8mb4_bin NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL UNIQUE,
    department_id BIGINT NOT NULL,
    template_code VARCHAR(32) NOT NULL UNIQUE,
    FOREIGN KEY(department_id) REFERENCES t_department(id),
    CHECK (id < 0 AND code IN ('SUPPORT_MEMBER','SUPPORT_LEAD','RD_MEMBER','RD_LEAD'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO t_review_role(id,code,name,department_id,template_code)
SELECT v.id,v.code,v.name,
    (SELECT id FROM t_department WHERE dept_no='ROOT'),v.code
FROM (
 SELECT -101 id,'SUPPORT_MEMBER' code,'支持组员' name
 UNION ALL SELECT -102,'SUPPORT_LEAD','支持组长'
 UNION ALL SELECT -103,'RD_MEMBER','研发组员'
 UNION ALL SELECT -104,'RD_LEAD','研发组长'
) v;
-- A collision aborts migration without changing any ordinary permission role.
INSERT INTO t_review_role SELECT p.* FROM t_review_role p JOIN t_role r
    ON r.name=p.name OR UPPER(r.role_code)=p.code;

CREATE TABLE t_review_assignment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    effective_month DATE NOT NULL,
    role_id BIGINT,
    version BIGINT NOT NULL,
    changed_by BIGINT NOT NULL,
    changed_at DATETIME(3) NOT NULL,
    UNIQUE KEY uq_user_month(user_id,effective_month),
    CHECK (DAYOFMONTH(effective_month)=1 AND version>0),
    FOREIGN KEY(user_id) REFERENCES t_user(id),
    FOREIGN KEY(role_id) REFERENCES t_review_role(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_review_member (
    month DATE NOT NULL,
    user_id BIGINT NOT NULL,
    role_id BIGINT,
    department_id BIGINT NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    scope_kind VARCHAR(16) NOT NULL,
    assignment_id BIGINT,
    PRIMARY KEY(month,user_id),
    KEY ix_review_group(month,role_id,user_id),
    FOREIGN KEY(role_id) REFERENCES t_review_role(id),
    FOREIGN KEY(assignment_id) REFERENCES t_review_assignment(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
