CREATE TABLE t_oa_schedule (
    id TINYINT NOT NULL PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    daily_time TIME,
    next_due_at DATETIME(3),
    version BIGINT NOT NULL DEFAULT 0,
    authorized_by BIGINT,
    updated_at DATETIME(3) NOT NULL,
    FOREIGN KEY (authorized_by) REFERENCES t_user(id),
    CHECK (id=1 AND version>=0),
    CHECK (daily_time IS NULL OR (daily_time BETWEEN '00:00:00' AND '23:59:00' AND SECOND(daily_time)=0)),
    CHECK ((enabled=0 AND next_due_at IS NULL)
        OR (enabled=1 AND daily_time IS NOT NULL AND next_due_at IS NOT NULL AND authorized_by IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO t_oa_schedule(id,updated_at) VALUES (1,UTC_TIMESTAMP(3));

CREATE TABLE t_oa_schedule_round (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    business_date DATE NOT NULL UNIQUE,
    planned_at DATETIME(3) NOT NULL,
    schedule_version BIGINT NOT NULL,
    authorized_by BIGINT NOT NULL,
    state VARCHAR(16) NOT NULL,
    started_at DATETIME(3),
    finished_at DATETIME(3),
    reason_code VARCHAR(32),
    FOREIGN KEY(authorized_by) REFERENCES t_user(id),
    KEY ix_oa_schedule_open (state,planned_at),
    CHECK (schedule_version>=0),
    CHECK (state IN ('RUNNING','SUCCEEDED','SKIPPED','MISSED','PARTIAL','FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE t_oa_schedule_item (
    round_id BIGINT NOT NULL,
    workflow_type VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    config_version BIGINT,
    enabled_snapshot BOOLEAN,
    start_date DATE,
    date_kind VARCHAR(8) NOT NULL,
    dispatch_snapshot JSON,
    state VARCHAR(16) NOT NULL,
    reason_code VARCHAR(32),
    started_at DATETIME(3),
    finished_at DATETIME(3),
    issue_run_id BIGINT UNIQUE,
    support_run_id BIGINT UNIQUE,
    created_count INT,
    updated_count INT,
    unchanged_count INT,
    failed_count INT,
    PRIMARY KEY(round_id,workflow_type),
    FOREIGN KEY(round_id) REFERENCES t_oa_schedule_round(id),
    FOREIGN KEY(issue_run_id) REFERENCES t_oa_sync_run(id),
    FOREIGN KEY(support_run_id) REFERENCES t_presales_oa_sync_run(id),
    CHECK (workflow_type IN ('COM04','SER01','BSAL05','BSCM04','SER02')),
    CHECK (date_kind=IF(workflow_type='BSAL05','APPLY','ARCHIVE')),
    CHECK ((workflow_type='BSCM04' AND support_run_id IS NULL)
        OR (workflow_type<>'BSCM04' AND issue_run_id IS NULL)),
    CHECK (state IN ('PENDING','RUNNING','SUCCEEDED','PARTIAL_FAILED','FAILED','SKIPPED')),
    CHECK (dispatch_snapshot IS NULL OR state='PENDING'),
    CHECK (config_version IS NULL OR config_version>=0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
