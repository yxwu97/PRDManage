CREATE TABLE t_review_oa_fact (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    workflow_type VARCHAR(16) NOT NULL,
    danh VARCHAR(160) NOT NULL,
    source_id BIGINT NOT NULL,
    run_id BIGINT NOT NULL,
    observed_at DATETIME(3) NOT NULL,
    node_name VARCHAR(512),
    applied_on DATE,
    plan_on DATE,
    completed_at DATETIME(3),
    completion_field VARCHAR(64),
    digest CHAR(64) NOT NULL,
    quality VARCHAR(32) NOT NULL,
    owner_ids JSON NOT NULL,
    UNIQUE KEY uq_fact(workflow_type,danh,run_id),
    KEY ix_fact_time(workflow_type,danh,observed_at,id),
    UNIQUE KEY uq_fact_ref(workflow_type,danh,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE t_review_coverage (
    workflow_type VARCHAR(16) NOT NULL,
    run_id BIGINT NOT NULL,
    cutoff_date DATE NOT NULL,
    state VARCHAR(16) NOT NULL,
    baseline_ref VARCHAR(512),
    difference_ref TEXT,
    checked_at DATETIME(3) NOT NULL,
    PRIMARY KEY(workflow_type,run_id,cutoff_date),
    KEY ix_coverage_date(cutoff_date,workflow_type,checked_at),
    CHECK (state IN ('UNKNOWN','INCOMPLETE','COMPLETE')),
    CHECK (state <> 'COMPLETE' OR baseline_ref IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE t_review_observation (
    workflow_type VARCHAR(16) NOT NULL,
    run_id BIGINT NOT NULL,
    danh VARCHAR(160) NOT NULL,
    fact_id BIGINT NOT NULL,
    PRIMARY KEY(workflow_type,run_id,danh),
    FOREIGN KEY(workflow_type,danh,fact_id) REFERENCES t_review_oa_fact(workflow_type,danh,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE t_review_input (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    month DATE NOT NULL,
    revision BIGINT NOT NULL,
    source_type VARCHAR(16) NOT NULL,
    source_key VARCHAR(160) NOT NULL,
    fact_id BIGINT,
    source_version VARCHAR(160),
    state VARCHAR(16) NOT NULL,
    planned_on DATE,
    completed_on DATE,
    overdue_days INT NOT NULL,
    reason VARCHAR(512),
    label TEXT,
    UNIQUE KEY uq_review_input(month,revision,source_type,source_key),
    FOREIGN KEY(fact_id) REFERENCES t_review_oa_fact(id),
    CHECK (state IN ('INCLUDED','EXCLUDED','PENDING') AND overdue_days>=0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE t_review_owner (
    input_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    PRIMARY KEY(input_id,user_id),
    KEY ix_owner_user(user_id,input_id),
    FOREIGN KEY(input_id) REFERENCES t_review_input(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_review_sheet (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    month DATE NOT NULL,
    user_id BIGINT NOT NULL,
    role_id BIGINT,
    revision BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL,
    total DECIMAL(8,2),
    rating VARCHAR(120),
    feedback TEXT,
    self_confirmation TEXT,
    approval TEXT,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uq_sheet(month,user_id,revision),
    KEY ix_sheet_revision(month,revision,role_id,user_id),
    FOREIGN KEY(month,user_id) REFERENCES t_review_member(month,user_id),
    CHECK (state IN ('READY','PENDING','FROZEN') AND (total IS NULL OR total>=0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_review_task (
    sheet_id BIGINT NOT NULL,
    indicator VARCHAR(32) NOT NULL,
    input_id BIGINT NOT NULL,
    scope_reason VARCHAR(32) NOT NULL,
    PRIMARY KEY(sheet_id,input_id),
    KEY ix_task_indicator(sheet_id,indicator,input_id),
    FOREIGN KEY(sheet_id) REFERENCES t_review_sheet(id),
    FOREIGN KEY(input_id) REFERENCES t_review_input(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_review_event (
    sheet_id BIGINT NOT NULL,
    event_key VARCHAR(128) NOT NULL,
    indicator VARCHAR(32) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    quantity INT NOT NULL,
    recognized_points DECIMAL(8,2),
    provider VARCHAR(200),
    evidence_ref VARCHAR(512),
    status VARCHAR(16) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY(sheet_id,event_key),
    FOREIGN KEY(sheet_id) REFERENCES t_review_sheet(id),
    CHECK (quantity>=0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE t_review_line (
    sheet_id BIGINT NOT NULL,
    indicator VARCHAR(32) NOT NULL,
    ordinal INT NOT NULL,
    category VARCHAR(64) NOT NULL,
    title VARCHAR(160) NOT NULL,
    target VARCHAR(200),
    actual VARCHAR(512),
    method TEXT,
    weight INT,
    rule_text TEXT,
    provider VARCHAR(200),
    base DECIMAL(8,2),
    bonus DECIMAL(8,2),
    deduction DECIMAL(8,2),
    score DECIMAL(8,2),
    status VARCHAR(32) NOT NULL,
    PRIMARY KEY(sheet_id,indicator),
    FOREIGN KEY(sheet_id) REFERENCES t_review_sheet(id),
    CHECK (score IS NULL OR (score>=0 AND score<=IF(weight IS NULL,5,base*2)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_review_difference (
    month DATE NOT NULL,
    fact_id BIGINT NOT NULL,
    observed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(month,fact_id),
    FOREIGN KEY(fact_id) REFERENCES t_review_oa_fact(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
