CREATE TABLE t_review_legacy_fact (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    month DATE NOT NULL,
    dimension VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id BIGINT NOT NULL,
    source_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    facts JSON NOT NULL,
    ownership JSON NOT NULL,
    scope_basis JSON NOT NULL,
    adjustments JSON NOT NULL,
    attachment_refs JSON NOT NULL,
    display_fields JSON NOT NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uq_review_history_source (archive_batch,month,dimension,user_id,source_key),
    KEY ix_review_history_scope (archive_batch,dimension,user_id,source_key),
    CONSTRAINT ck_review_history_month CHECK (DAYOFMONTH(month)=1)
) ENGINE=InnoDB;

CREATE TABLE t_review_legacy_result (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    month DATE NOT NULL,
    dimension VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id BIGINT NOT NULL,
    scope_key VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    base_score DECIMAL(12,2) NOT NULL,
    adjustment_score DECIMAL(18,2) NOT NULL,
    final_score DECIMAL(12,2) NOT NULL,
    detail_checksum CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uq_review_history_result (archive_batch,month,dimension,user_id,scope_key),
    CONSTRAINT ck_review_history_result CHECK (DAYOFMONTH(month)=1 AND dimension IN ('ISSUE','TASK'))
) ENGINE=InnoDB;

-- Narrow projections preserve MySQL column types and indexes for replay of the original scoring SQL.
CREATE TABLE t_review_snapshot_user (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,id,user_no,display_name,department_id,status,employment_status FROM t_user WHERE FALSE;

CREATE TABLE t_review_snapshot_department (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,id,name FROM t_department WHERE FALSE;

CREATE TABLE t_review_snapshot_role (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,id,role_code,status FROM t_role WHERE FALSE;

CREATE TABLE t_review_snapshot_department_role (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,department_id,role_id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,department_id,role_id FROM t_department_role WHERE FALSE;

CREATE TABLE t_review_snapshot_user_role (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,user_id,role_id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,user_id,role_id FROM t_user_role WHERE FALSE;

CREATE TABLE t_review_snapshot_issue (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,id,issue_no,title,status,proposed_on,expected_completion_date,actual_completion_date FROM t_issue WHERE FALSE;

CREATE TABLE t_review_snapshot_issue_participant (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,issue_id,user_id,role)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,issue_id,user_id,role FROM t_issue_participant WHERE FALSE;

CREATE TABLE t_review_snapshot_rd_task (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,id,task_no,name,status,project_id,planned_end_date,actual_end_date,create_time FROM t_rd_task WHERE FALSE;

CREATE TABLE t_review_snapshot_rd_task_participant (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,task_id,user_id,role)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,task_id,user_id,role FROM t_rd_task_participant WHERE FALSE;

CREATE TABLE t_review_snapshot_rd_project (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,id,project_no,name,parent_id,archived_at FROM t_rd_project WHERE FALSE;

CREATE TABLE t_review_snapshot_performance_adjustment (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,id,user_id,assessment_month,module_type,business_id,business_key,adjustment_score,description,adjusted_by,adjusted_on FROM t_performance_adjustment WHERE FALSE;

CREATE TABLE t_review_snapshot_presales_support (
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (archive_batch,id)
) ENGINE=InnoDB AS SELECT CAST('' AS CHAR(64) CHARACTER SET ascii) COLLATE ascii_bin AS archive_batch,id,support_no,title,workflow_type FROM t_presales_support WHERE FALSE;
