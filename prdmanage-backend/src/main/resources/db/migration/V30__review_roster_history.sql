CREATE TABLE t_review_roster_history (
    user_id BIGINT NOT NULL,
    effective_month DATE NOT NULL,
    department_id BIGINT NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    employment_status VARCHAR(24) NOT NULL,
    hire_date DATE,
    departure_date DATE,
    is_system_admin BOOLEAN NOT NULL,
    verified BOOLEAN NOT NULL,
    observed_at DATETIME(3) NOT NULL,
    PRIMARY KEY(user_id,effective_month),
    CHECK (DAYOFMONTH(effective_month)=1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE t_review_member
    MODIFY department_id BIGINT NULL,
    ADD COLUMN roster_verified BOOLEAN NOT NULL DEFAULT TRUE;

-- The current profile establishes a future baseline, never a retrospective assignment.
-- Avoid changing existing monthly snapshots, including the approved first month.
SET @review_month = CAST(DATE_FORMAT(UTC_TIMESTAMP(3) + INTERVAL 8 HOUR,'%Y-%m-01') AS DATE);
INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,
    employment_status,hire_date,departure_date,is_system_admin,verified,observed_at)
SELECT id,@review_month,department_id,display_name,employment_status,hire_date,departure_date,is_system_admin,
    update_time < @review_month - INTERVAL 8 HOUR,UTC_TIMESTAMP(3) FROM t_user;

INSERT INTO t_review_roster_history(user_id,effective_month,department_id,display_name,
    employment_status,hire_date,departure_date,is_system_admin,verified,observed_at)
SELECT id,@review_month + INTERVAL 1 MONTH,department_id,display_name,
    employment_status,hire_date,departure_date,is_system_admin,TRUE,UTC_TIMESTAMP(3) FROM t_user;
