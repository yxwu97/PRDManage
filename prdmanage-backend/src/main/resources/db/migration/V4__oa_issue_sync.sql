CREATE TABLE t_customer (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    customer_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    normalized_name VARCHAR(768) COLLATE utf8mb4_bin NOT NULL,
    original_name TEXT NOT NULL,
    UNIQUE KEY uq_customer_no (customer_no),
    UNIQUE KEY uq_customer_normalized_name (normalized_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE t_issue
    ADD COLUMN customer_id BIGINT NULL,
    ADD INDEX ix_issue_customer (customer_id),
    ADD CONSTRAINT fk_issue_customer FOREIGN KEY (customer_id) REFERENCES t_customer (id);

INSERT INTO t_number_sequence (sequence_key, prefix, next_value, update_time)
VALUES ('CUSTOMER', 'CUS-', 1, UTC_TIMESTAMP(3));

CREATE TABLE t_oa_sync_config (
    id TINYINT NOT NULL PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    endpoint_url VARCHAR(2048) NOT NULL,
    start_date DATE NOT NULL,
    timeout_seconds INT NOT NULL DEFAULT 180,
    priority_item_id BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_oa_config_singleton CHECK (id = 1),
    CONSTRAINT ck_oa_config_timeout CHECK (timeout_seconds BETWEEN 5 AND 600),
    CONSTRAINT fk_oa_config_priority FOREIGN KEY (priority_item_id) REFERENCES t_dictionary_item (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO t_oa_sync_config (id, endpoint_url, start_date, priority_item_id)
VALUES (1, 'http://oa.invengo.cn/TuShu/getWorkflowInfo', DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR),
    (SELECT i.id FROM t_dictionary_item i JOIN t_dictionary d ON d.id = i.dictionary_id
      WHERE d.dict_code = 'ISSUE_PRIORITY' AND i.item_code = 'MEDIUM'));

CREATE TABLE t_oa_sync_run (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    started_by BIGINT NOT NULL,
    config_snapshot JSON NOT NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    stage VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    raw_row_count INT,
    total_count INT,
    created_count INT NOT NULL DEFAULT 0,
    updated_count INT NOT NULL DEFAULT 0,
    unchanged_count INT NOT NULL DEFAULT 0,
    failed_count INT NOT NULL DEFAULT 0,
    pending_count INT NOT NULL DEFAULT 0,
    batch_error TEXT,
    started_at DATETIME(3) NOT NULL,
    finished_at DATETIME(3),
    KEY ix_oa_run_status (status, id),
    CONSTRAINT fk_oa_run_user FOREIGN KEY (started_by) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_oa_sync_failure (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_id BIGINT NOT NULL,
    danh LONGTEXT,
    row_numbers JSON NOT NULL,
    archive_date TEXT,
    stage VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    error_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason TEXT NOT NULL,
    raw_rows JSON NOT NULL,
    KEY ix_oa_failure_run (run_id, id),
    CONSTRAINT fk_oa_failure_run FOREIGN KEY (run_id) REFERENCES t_oa_sync_run (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_issue_oa_source (
    issue_id BIGINT NOT NULL PRIMARY KEY,
    danh VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    raw_rows JSON NOT NULL,
    synced_at DATETIME(3) NOT NULL,
    content_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    applied_values JSON NOT NULL,
    pending_customer BOOLEAN NOT NULL DEFAULT FALSE,
    pending_product BOOLEAN NOT NULL DEFAULT FALSE,
    pending_type BOOLEAN NOT NULL DEFAULT FALSE,
    pending_conflict BOOLEAN NOT NULL DEFAULT FALSE,
    customer_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    type_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    reviewed_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    UNIQUE KEY uq_issue_oa_danh (danh),
    CONSTRAINT fk_oa_source_issue FOREIGN KEY (issue_id) REFERENCES t_issue (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
