CREATE TABLE t_presales_support (
    id BIGINT NOT NULL AUTO_INCREMENT,
    support_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    title VARCHAR(200) NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    importance_item_id BIGINT,
    urgency_item_id BIGINT,
    rd_project_id BIGINT,
    integration_project_id BIGINT,
    product_id BIGINT,
    device_model_id BIGINT,
    software_product_id BIGINT,
    customer_id BIGINT,
    proposed_by BIGINT NOT NULL,
    proposed_on DATE NOT NULL,
    requirement_html MEDIUMTEXT NOT NULL,
    solution_html MEDIUMTEXT,
    report_html MEDIUMTEXT,
    description TEXT,
    assigned_by BIGINT,
    assigned_on DATE,
    assigned_at DATETIME(3),
    required_completion_date DATE,
    actual_completion_date DATE,
    resolved_by BIGINT,
    resolved_on DATE,
    resolved_at DATETIME(3),
    closed_by BIGINT,
    closed_on DATE,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_presales_support_no (support_no),
    KEY ix_presales_update (update_time, id),
    KEY ix_presales_status_update (status, update_time, id),
    KEY ix_presales_proposed_update (proposed_on, update_time, id),
    KEY ix_presales_importance_update (importance_item_id, update_time, id),
    KEY ix_presales_urgency_update (urgency_item_id, update_time, id),
    KEY ix_presales_rd_project_update (rd_project_id, update_time, id),
    KEY ix_presales_integration_project_update (integration_project_id, update_time, id),
    KEY ix_presales_product_update (product_id, update_time, id),
    KEY ix_presales_device_model_update (device_model_id, update_time, id),
    KEY ix_presales_software_product_update (software_product_id, update_time, id),
    KEY ix_presales_customer_update (customer_id, update_time, id),
    KEY ix_presales_proposer_update (proposed_by, update_time, id),
    CONSTRAINT fk_presales_importance FOREIGN KEY (importance_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT fk_presales_urgency FOREIGN KEY (urgency_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT fk_presales_rd_project FOREIGN KEY (rd_project_id) REFERENCES t_rd_project (id),
    CONSTRAINT fk_presales_integration_project FOREIGN KEY (integration_project_id) REFERENCES t_integration_project (id),
    CONSTRAINT fk_presales_product FOREIGN KEY (product_id) REFERENCES t_product (id),
    CONSTRAINT fk_presales_device_model FOREIGN KEY (device_model_id) REFERENCES t_device_model (id),
    CONSTRAINT fk_presales_software_product FOREIGN KEY (software_product_id) REFERENCES t_software_product (id),
    CONSTRAINT fk_presales_customer FOREIGN KEY (customer_id) REFERENCES t_customer (id),
    CONSTRAINT fk_presales_proposer FOREIGN KEY (proposed_by) REFERENCES t_user (id),
    CONSTRAINT fk_presales_assigner FOREIGN KEY (assigned_by) REFERENCES t_user (id),
    CONSTRAINT fk_presales_resolver FOREIGN KEY (resolved_by) REFERENCES t_user (id),
    CONSTRAINT fk_presales_closer FOREIGN KEY (closed_by) REFERENCES t_user (id),
    CONSTRAINT ck_presales_status CHECK (status IN ('UNASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'CLOSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_presales_support_participant (
    support_id BIGINT NOT NULL,
    role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (support_id, role, user_id),
    KEY ix_presales_participant_user (user_id, role, support_id),
    CONSTRAINT fk_presales_participant_support FOREIGN KEY (support_id) REFERENCES t_presales_support (id),
    CONSTRAINT fk_presales_participant_user FOREIGN KEY (user_id) REFERENCES t_user (id),
    CONSTRAINT ck_presales_participant_role CHECK (role IN ('OWNER', 'REVIEWER', 'ASSISTANT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_presales_support_transition (
    id BIGINT NOT NULL AUTO_INCREMENT,
    support_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    from_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    to_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason TEXT,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY ix_presales_transition_support_time (support_id, create_time, id),
    CONSTRAINT fk_presales_transition_support FOREIGN KEY (support_id) REFERENCES t_presales_support (id),
    CONSTRAINT fk_presales_transition_actor FOREIGN KEY (actor_id) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_presales_support_attachment (
    support_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    purpose VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (support_id, file_id),
    UNIQUE KEY uq_presales_attachment_file (file_id),
    CONSTRAINT fk_presales_attachment_support FOREIGN KEY (support_id) REFERENCES t_presales_support (id),
    CONSTRAINT fk_presales_attachment_file FOREIGN KEY (file_id) REFERENCES t_file (id),
    CONSTRAINT ck_presales_attachment_purpose CHECK (
        purpose IN ('ATTACHMENT', 'REQUIREMENT_IMAGE', 'SOLUTION_IMAGE', 'REPORT_IMAGE')
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_presales_oa_sync_config (
    id TINYINT NOT NULL PRIMARY KEY,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    endpoint_url VARCHAR(2048) NOT NULL,
    start_date DATE NOT NULL,
    timeout_seconds INT NOT NULL DEFAULT 180,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_presales_oa_config_singleton CHECK (id = 1),
    CONSTRAINT ck_presales_oa_config_timeout CHECK (timeout_seconds BETWEEN 5 AND 600)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO t_presales_oa_sync_config (id, endpoint_url, start_date)
SELECT 1, endpoint_url, DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR)
FROM t_oa_sync_config WHERE id = 1;

CREATE TABLE t_presales_oa_sync_run (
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
    KEY ix_presales_oa_run_status (status, id),
    CONSTRAINT fk_presales_oa_run_user FOREIGN KEY (started_by) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_presales_oa_sync_failure (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_id BIGINT NOT NULL,
    danh LONGTEXT,
    row_numbers JSON NOT NULL,
    archive_date TEXT,
    stage VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    error_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason TEXT NOT NULL,
    raw_rows JSON NOT NULL,
    KEY ix_presales_oa_failure_run (run_id, id),
    CONSTRAINT fk_presales_oa_failure_run FOREIGN KEY (run_id) REFERENCES t_presales_oa_sync_run (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_presales_oa_source (
    support_id BIGINT NOT NULL PRIMARY KEY,
    danh VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    raw_rows JSON NOT NULL,
    synced_at DATETIME(3) NOT NULL,
    content_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    applied_values JSON NOT NULL,
    pending_customer BOOLEAN NOT NULL DEFAULT FALSE,
    pending_conflict BOOLEAN NOT NULL DEFAULT FALSE,
    customer_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    reviewed_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    mapping_version SMALLINT UNSIGNED NOT NULL DEFAULT 1,
    mapping_values JSON,
    UNIQUE KEY uq_presales_oa_danh (danh),
    CONSTRAINT fk_presales_oa_source_support FOREIGN KEY (support_id) REFERENCES t_presales_support (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO t_number_sequence (sequence_key, prefix, next_value, update_time)
VALUES ('PRESALES_SUPPORT', 'SUP-', 1, UTC_TIMESTAMP(3));

ALTER TABLE t_document
    DROP CHECK ck_document_object,
    ADD CONSTRAINT ck_document_object CHECK (
        target_type IN ('RD_PROJECT', 'RD_TASK', 'ISSUE', 'INTEGRATION_PROJECT', 'INTEGRATION_TASK',
                        'HARDWARE_PRODUCT', 'SOFTWARE_PRODUCT', 'DEVICE_MODEL', 'PRESALES_SUPPORT') AND target_id > 0
    );
