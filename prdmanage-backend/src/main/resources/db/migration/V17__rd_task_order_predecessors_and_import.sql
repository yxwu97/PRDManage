ALTER TABLE t_rd_task DROP CHECK ck_rd_task_status;

ALTER TABLE t_rd_task
    ADD COLUMN predecessor_task_ids VARCHAR(500) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT '0'
        AFTER priority_item_id,
    ADD COLUMN sort_order INT NOT NULL DEFAULT 0 AFTER predecessor_task_ids,
    ADD CONSTRAINT ck_rd_task_status CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'ON_HOLD', 'COMPLETED', 'CANCELLED')),
    ADD CONSTRAINT ck_rd_task_predecessors CHECK (REGEXP_LIKE(predecessor_task_ids, '^(0|[1-9][0-9]*(,[1-9][0-9]*)*)$', 'c')),
    ADD CONSTRAINT ck_rd_task_sort_order CHECK (sort_order >= 0),
    ADD KEY ix_rd_task_project_sort (project_id, sort_order, id),
    ADD KEY ix_rd_task_sort (sort_order, id);

UPDATE t_rd_task t
JOIN (
    SELECT id, ROW_NUMBER() OVER (PARTITION BY project_id ORDER BY id) AS task_order
    FROM t_rd_task
) ordered ON ordered.id = t.id
SET t.sort_order = ordered.task_order;

CREATE TABLE t_rd_project_import_run (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    started_by BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sheet_count INT NOT NULL,
    processed_sheets INT NOT NULL DEFAULT 0,
    current_sheet_name VARCHAR(31),
    total_rows INT NOT NULL,
    processed_rows INT NOT NULL DEFAULT 0,
    succeeded_count INT NOT NULL DEFAULT 0,
    failed_count INT NOT NULL DEFAULT 0,
    created_project_count INT NOT NULL DEFAULT 0,
    created_package_count INT NOT NULL DEFAULT 0,
    created_task_count INT NOT NULL DEFAULT 0,
    updated_task_count INT NOT NULL DEFAULT 0,
    imported_document_count INT NOT NULL DEFAULT 0,
    batch_error TEXT,
    started_at DATETIME(3) NOT NULL,
    finished_at DATETIME(3),
    CONSTRAINT fk_rd_project_import_run_user FOREIGN KEY (started_by) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_rd_project_import_failure (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_id BIGINT NOT NULL,
    sheet_name VARCHAR(31) NOT NULL,
    `row_number` INT,
    record_kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    work_content TEXT,
    parent_name TEXT,
    error_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason TEXT NOT NULL,
    raw_row JSON,
    KEY ix_rd_project_import_failure_run (run_id, id),
    CONSTRAINT fk_rd_project_import_failure_run FOREIGN KEY (run_id) REFERENCES t_rd_project_import_run (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT IGNORE INTO t_role_permission (role_id, module_code, permission_kind, permission_code, create_time)
SELECT id, 'RD_TASK', 'ACTION', 'DELETE', UTC_TIMESTAMP(3)
FROM t_role
WHERE role_source = 'BUILTIN' AND role_code IN ('SYS_ADMIN', 'RD_ENGINEER', 'COLLABORATOR');
