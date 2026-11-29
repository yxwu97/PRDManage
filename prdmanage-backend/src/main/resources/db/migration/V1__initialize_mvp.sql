CREATE TABLE t_number_sequence (
    sequence_key VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    prefix VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    next_value BIGINT NOT NULL,
    update_time DATETIME(3) NOT NULL,
    PRIMARY KEY (sequence_key),
    CONSTRAINT ck_number_sequence_value CHECK (next_value > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_tree_guard (
    tree_key VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (tree_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_department (
    id BIGINT NOT NULL AUTO_INCREMENT,
    parent_id BIGINT,
    dept_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    leader_id BIGINT,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    description TEXT,
    sort_order INT NOT NULL DEFAULT 0,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_department_no (dept_no),
    KEY ix_department_parent_sort (parent_id, sort_order, id),
    KEY ix_department_leader (leader_id),
    CONSTRAINT fk_department_parent FOREIGN KEY (parent_id) REFERENCES t_department (id),
    CONSTRAINT ck_department_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    department_id BIGINT NOT NULL,
    job_title VARCHAR(100),
    phone VARCHAR(32),
    email VARCHAR(254),
    password_hash VARCHAR(100),
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    is_system_admin BOOLEAN NOT NULL DEFAULT FALSE,
    session_epoch BIGINT NOT NULL DEFAULT 0,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_user_no (user_no),
    KEY ix_user_department_status (department_id, status, id),
    KEY ix_user_status_name (status, display_name, id),
    CONSTRAINT fk_user_department FOREIGN KEY (department_id) REFERENCES t_department (id),
    CONSTRAINT ck_user_status CHECK (status IN ('PENDING_ACTIVATION', 'ACTIVE', 'DISABLED')),
    CONSTRAINT ck_user_active_password CHECK (status <> 'ACTIVE' OR password_hash IS NOT NULL),
    CONSTRAINT ck_user_epoch CHECK (session_epoch >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE t_department
    ADD CONSTRAINT fk_department_leader FOREIGN KEY (leader_id) REFERENCES t_user (id);

CREATE TABLE t_user_activation (
    user_id BIGINT NOT NULL,
    token_digest BINARY(32) NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    used_at DATETIME(3),
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    PRIMARY KEY (user_id),
    UNIQUE KEY uq_user_activation_digest (token_digest),
    CONSTRAINT fk_user_activation_user FOREIGN KEY (user_id) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_dictionary (
    id BIGINT NOT NULL AUTO_INCREMENT,
    dict_code VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_dictionary_code (dict_code),
    CONSTRAINT ck_dictionary_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_dictionary_item (
    id BIGINT NOT NULL AUTO_INCREMENT,
    dictionary_id BIGINT NOT NULL,
    item_code VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    label VARCHAR(120) NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_dictionary_item_code (dictionary_id, item_code),
    KEY ix_dictionary_item_status_sort (dictionary_id, status, sort_order, id),
    CONSTRAINT fk_dictionary_item_dictionary FOREIGN KEY (dictionary_id) REFERENCES t_dictionary (id),
    CONSTRAINT ck_dictionary_item_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_operation_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    actor_id BIGINT,
    target_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id BIGINT NOT NULL,
    action VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    change_summary JSON,
    request_id VARCHAR(64),
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY ix_operation_log_target (target_type, target_id, create_time, id),
    KEY ix_operation_log_actor (actor_id, create_time, id),
    CONSTRAINT fk_operation_log_actor FOREIGN KEY (actor_id) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_file (
    id BIGINT NOT NULL AUTO_INCREMENT,
    storage_key VARBINARY(255) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    upload_purpose VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    media_type VARCHAR(127),
    size_bytes BIGINT,
    uploaded_by BIGINT NOT NULL,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    expires_at DATETIME(3),
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_file_storage_key (storage_key),
    KEY ix_file_state_expiration (state, expires_at, id),
    KEY ix_file_uploader (uploaded_by),
    CONSTRAINT fk_file_uploader FOREIGN KEY (uploaded_by) REFERENCES t_user (id),
    CONSTRAINT ck_file_state CHECK (state IN ('UPLOADING', 'TEMP', 'BOUND', 'UNBOUND', 'PURGING', 'PURGED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_rd_project (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    parent_id BIGINT,
    manager_id BIGINT,
    project_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    development_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    project_size VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    start_date DATE,
    planned_end_date DATE,
    actual_end_date DATE,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    archived_at DATETIME(3),
    archived_by BIGINT,
    PRIMARY KEY (id),
    UNIQUE KEY uq_rd_project_no (project_no),
    KEY ix_rd_project_parent_archive (parent_id, archived_at, id),
    KEY ix_rd_project_archive_update (archived_at, update_time, id),
    KEY ix_rd_project_type_status (project_type, status, archived_at, update_time, id),
    KEY ix_rd_project_manager (manager_id),
    KEY ix_rd_project_archived_by (archived_by),
    CONSTRAINT fk_rd_project_parent FOREIGN KEY (parent_id) REFERENCES t_rd_project (id),
    CONSTRAINT fk_rd_project_manager FOREIGN KEY (manager_id) REFERENCES t_user (id),
    CONSTRAINT fk_rd_project_archived_by FOREIGN KEY (archived_by) REFERENCES t_user (id),
    CONSTRAINT ck_rd_project_type CHECK (project_type IN ('HARDWARE', 'SOFTWARE')),
    CONSTRAINT ck_rd_project_development CHECK (development_type IN ('PROJECT_BASED', 'ITERATION', 'NEW_PRODUCT')),
    CONSTRAINT ck_rd_project_size CHECK (project_size IN ('MICRO', 'SMALL', 'MEDIUM', 'LARGE')),
    CONSTRAINT ck_rd_project_status CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'ON_HOLD', 'CLOSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_rd_project_member (
    project_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    responsibility VARCHAR(120),
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    PRIMARY KEY (project_id, user_id),
    KEY ix_rd_project_member_user (user_id, project_id),
    CONSTRAINT fk_rd_project_member_project FOREIGN KEY (project_id) REFERENCES t_rd_project (id),
    CONSTRAINT fk_rd_project_member_user FOREIGN KEY (user_id) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_rd_task_package (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_id BIGINT NOT NULL,
    package_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    source_description TEXT,
    issued_by BIGINT NOT NULL,
    issued_on DATE NOT NULL,
    due_date DATE,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_rd_task_package_no (package_no),
    UNIQUE KEY uq_rd_task_package_project_id (project_id, id),
    KEY ix_rd_task_package_project_update (project_id, update_time, id),
    KEY ix_rd_task_package_issuer (issued_by),
    CONSTRAINT fk_rd_task_package_project FOREIGN KEY (project_id) REFERENCES t_rd_project (id),
    CONSTRAINT fk_rd_task_package_issuer FOREIGN KEY (issued_by) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_issue (
    id BIGINT NOT NULL AUTO_INCREMENT,
    issue_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    title VARCHAR(200) NOT NULL,
    type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    priority_item_id BIGINT,
    importance_item_id BIGINT,
    urgency_item_id BIGINT,
    module_item_id BIGINT,
    rd_project_id BIGINT,
    proposed_by BIGINT NOT NULL,
    proposed_on DATE NOT NULL,
    problem_html MEDIUMTEXT NOT NULL,
    reproduction_steps TEXT,
    assigned_by BIGINT,
    assigned_at DATETIME(3),
    solution_html MEDIUMTEXT,
    resolved_by BIGINT,
    resolved_on DATE,
    resolved_at DATETIME(3),
    closed_by BIGINT,
    closed_on DATE,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_issue_no (issue_no),
    KEY ix_issue_status_update (status, update_time, id),
    KEY ix_issue_project_status_update (rd_project_id, status, update_time, id),
    KEY ix_issue_proposer_update (proposed_by, update_time, id),
    KEY ix_issue_priority (priority_item_id),
    KEY ix_issue_importance (importance_item_id),
    KEY ix_issue_urgency (urgency_item_id),
    KEY ix_issue_module (module_item_id),
    KEY ix_issue_assigner (assigned_by),
    KEY ix_issue_resolver (resolved_by),
    KEY ix_issue_closer (closed_by),
    CONSTRAINT fk_issue_project FOREIGN KEY (rd_project_id) REFERENCES t_rd_project (id),
    CONSTRAINT fk_issue_priority FOREIGN KEY (priority_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT fk_issue_importance FOREIGN KEY (importance_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT fk_issue_urgency FOREIGN KEY (urgency_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT fk_issue_module FOREIGN KEY (module_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT fk_issue_proposer FOREIGN KEY (proposed_by) REFERENCES t_user (id),
    CONSTRAINT fk_issue_assigner FOREIGN KEY (assigned_by) REFERENCES t_user (id),
    CONSTRAINT fk_issue_resolver FOREIGN KEY (resolved_by) REFERENCES t_user (id),
    CONSTRAINT fk_issue_closer FOREIGN KEY (closed_by) REFERENCES t_user (id),
    CONSTRAINT ck_issue_type CHECK (type IN ('REQUIREMENT', 'BUG')),
    CONSTRAINT ck_issue_status CHECK (status IN ('UNASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'CLOSED')),
    CONSTRAINT ck_issue_bug_module CHECK (type = 'BUG' OR module_item_id IS NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_issue_participant (
    issue_id BIGINT NOT NULL,
    role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (issue_id, role, user_id),
    KEY ix_issue_participant_user (user_id, role, issue_id),
    CONSTRAINT fk_issue_participant_issue FOREIGN KEY (issue_id) REFERENCES t_issue (id),
    CONSTRAINT fk_issue_participant_user FOREIGN KEY (user_id) REFERENCES t_user (id),
    CONSTRAINT ck_issue_participant_role CHECK (role IN ('OWNER', 'REVIEWER', 'ASSISTANT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_issue_transition (
    id BIGINT NOT NULL AUTO_INCREMENT,
    issue_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    from_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    to_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason TEXT,
    verification_note TEXT,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY ix_issue_transition_issue_time (issue_id, create_time, id),
    KEY ix_issue_transition_actor (actor_id),
    CONSTRAINT fk_issue_transition_issue FOREIGN KEY (issue_id) REFERENCES t_issue (id),
    CONSTRAINT fk_issue_transition_actor FOREIGN KEY (actor_id) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_rd_task (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_id BIGINT NOT NULL,
    package_id BIGINT,
    source_issue_id BIGINT,
    task_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    priority_item_id BIGINT,
    planned_start_date DATE,
    planned_end_date DATE,
    actual_start_date DATE,
    actual_end_date DATE,
    deliverable TEXT,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_rd_task_no (task_no),
    KEY ix_rd_task_project_status_update (project_id, status, update_time, id),
    KEY ix_rd_task_project_package_end (project_id, package_id, status, planned_end_date, id),
    KEY ix_rd_task_source_issue_project (source_issue_id, project_id, id),
    KEY ix_rd_task_priority (priority_item_id),
    CONSTRAINT fk_rd_task_project FOREIGN KEY (project_id) REFERENCES t_rd_project (id),
    CONSTRAINT fk_rd_task_package FOREIGN KEY (project_id, package_id) REFERENCES t_rd_task_package (project_id, id),
    CONSTRAINT fk_rd_task_source_issue FOREIGN KEY (source_issue_id) REFERENCES t_issue (id),
    CONSTRAINT fk_rd_task_priority FOREIGN KEY (priority_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT ck_rd_task_status CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT ck_rd_task_planned_dates CHECK (planned_start_date <= planned_end_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_rd_task_participant (
    task_id BIGINT NOT NULL,
    role VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (task_id, role, user_id),
    KEY ix_rd_task_participant_user (user_id, role, task_id),
    CONSTRAINT fk_rd_task_participant_task FOREIGN KEY (task_id) REFERENCES t_rd_task (id),
    CONSTRAINT fk_rd_task_participant_user FOREIGN KEY (user_id) REFERENCES t_user (id),
    CONSTRAINT ck_rd_task_participant_role CHECK (role IN ('OWNER', 'REVIEWER', 'ASSISTANT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_rd_task_attachment (
    task_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (task_id, file_id),
    UNIQUE KEY uq_rd_task_attachment_file (file_id),
    CONSTRAINT fk_rd_task_attachment_task FOREIGN KEY (task_id) REFERENCES t_rd_task (id),
    CONSTRAINT fk_rd_task_attachment_file FOREIGN KEY (file_id) REFERENCES t_file (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_issue_attachment (
    issue_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    purpose VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (issue_id, file_id),
    UNIQUE KEY uq_issue_attachment_file (file_id),
    CONSTRAINT fk_issue_attachment_issue FOREIGN KEY (issue_id) REFERENCES t_issue (id),
    CONSTRAINT fk_issue_attachment_file FOREIGN KEY (file_id) REFERENCES t_file (id),
    CONSTRAINT ck_issue_attachment_purpose CHECK (purpose IN ('ATTACHMENT', 'PROBLEM_IMAGE', 'SOLUTION_IMAGE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_comment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    target_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id BIGINT NOT NULL,
    parent_id BIGINT,
    root_id BIGINT,
    depth SMALLINT NOT NULL,
    author_id BIGINT NOT NULL,
    body JSON NOT NULL,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    client_request_id VARBINARY(64) NOT NULL,
    request_digest BINARY(32) NOT NULL,
    removed_by BIGINT,
    removed_at DATETIME(3),
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_comment_author_request (author_id, client_request_id),
    UNIQUE KEY uq_comment_target_id (target_type, target_id, id),
    KEY ix_comment_target_parent_time (target_type, target_id, parent_id, create_time, id),
    KEY ix_comment_target_root (target_type, target_id, root_id),
    KEY ix_comment_removed_by (removed_by),
    CONSTRAINT fk_comment_parent FOREIGN KEY (target_type, target_id, parent_id)
        REFERENCES t_comment (target_type, target_id, id),
    CONSTRAINT fk_comment_root FOREIGN KEY (target_type, target_id, root_id)
        REFERENCES t_comment (target_type, target_id, id),
    CONSTRAINT fk_comment_author FOREIGN KEY (author_id) REFERENCES t_user (id),
    CONSTRAINT fk_comment_removed_by FOREIGN KEY (removed_by) REFERENCES t_user (id),
    CONSTRAINT ck_comment_state CHECK (state IN ('ACTIVE', 'REMOVED')),
    CONSTRAINT ck_comment_thread CHECK (
        (depth = 0 AND parent_id IS NULL AND root_id IS NULL)
        OR (depth > 0 AND parent_id IS NOT NULL AND root_id IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_comment_mention (
    comment_id BIGINT NOT NULL,
    mentioned_user_id BIGINT NOT NULL,
    display_name_snapshot VARCHAR(120) NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (comment_id, mentioned_user_id),
    KEY ix_comment_mention_user (mentioned_user_id),
    CONSTRAINT fk_comment_mention_comment FOREIGN KEY (comment_id) REFERENCES t_comment (id),
    CONSTRAINT fk_comment_mention_user FOREIGN KEY (mentioned_user_id) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_inbox_message (
    id BIGINT NOT NULL AUTO_INCREMENT,
    recipient_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    target_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id BIGINT NOT NULL,
    comment_id BIGINT NOT NULL,
    reason_mask TINYINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    read_at DATETIME(3),
    PRIMARY KEY (id),
    UNIQUE KEY uq_inbox_comment_recipient (comment_id, recipient_id),
    KEY ix_inbox_recipient_time (recipient_id, create_time, id),
    KEY ix_inbox_recipient_read_time (recipient_id, read_at, create_time, id),
    KEY ix_inbox_actor (actor_id),
    KEY ix_inbox_target_comment (target_type, target_id, comment_id),
    CONSTRAINT fk_inbox_recipient FOREIGN KEY (recipient_id) REFERENCES t_user (id),
    CONSTRAINT fk_inbox_actor FOREIGN KEY (actor_id) REFERENCES t_user (id),
    CONSTRAINT fk_inbox_comment FOREIGN KEY (target_type, target_id, comment_id)
        REFERENCES t_comment (target_type, target_id, id),
    CONSTRAINT ck_inbox_reason_mask CHECK (reason_mask BETWEEN 1 AND 3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

START TRANSACTION;

INSERT INTO t_number_sequence (sequence_key, prefix, next_value, update_time) VALUES
    ('RD_TASK_PACKAGE', 'TP-', 1, UTC_TIMESTAMP(3)),
    ('RD_TASK', 'TK-', 1, UTC_TIMESTAMP(3)),
    ('ISSUE', 'ISS-', 1, UTC_TIMESTAMP(3));

INSERT INTO t_tree_guard (tree_key) VALUES ('RD_PROJECT'), ('DEPARTMENT');

INSERT INTO t_dictionary (dict_code, name, status, create_time, update_time) VALUES
    ('RD_TASK_PRIORITY', '研发任务优先级', 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('ISSUE_PRIORITY', '工单优先级', 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('ISSUE_IMPORTANCE', '工单重要程度', 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('ISSUE_URGENCY', '工单紧急程度', 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('ISSUE_PRODUCT_MODULE', 'Bug 产品模块', 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

INSERT INTO t_dictionary_item (dictionary_id, item_code, label, status, sort_order, create_time, update_time)
SELECT d.id, i.item_code, i.label, 'ACTIVE', i.sort_order, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM t_dictionary d
CROSS JOIN (
    SELECT 'HIGH' AS item_code, '高' AS label, 10 AS sort_order
    UNION ALL SELECT 'MEDIUM', '中', 20
    UNION ALL SELECT 'LOW', '低', 30
) i
WHERE d.dict_code IN ('RD_TASK_PRIORITY', 'ISSUE_PRIORITY', 'ISSUE_IMPORTANCE', 'ISSUE_URGENCY')
ORDER BY d.id, i.sort_order;

INSERT INTO t_department (dept_no, name, status, create_time, update_time)
VALUES ('ROOT', '根部门', 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));

-- The operator issues the first credential through deploy/bootstrap-admin.sh.
INSERT INTO t_user (user_no, display_name, department_id, status, is_system_admin, create_time, update_time)
SELECT 'ADMIN', '系统管理员', id, 'PENDING_ACTIVATION', TRUE, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM t_department WHERE dept_no = 'ROOT';

COMMIT;
