CREATE TABLE t_review_period (
    id BIGINT NOT NULL AUTO_INCREMENT,
    month DATE NOT NULL,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    cutoff_date DATE NOT NULL,
    rule_version VARCHAR(64) NOT NULL DEFAULT '1',
    source_watermarks JSON NOT NULL DEFAULT (JSON_OBJECT()),
    revision BIGINT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    create_by BIGINT,
    update_by BIGINT,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uq_review_month (month),
    CONSTRAINT ck_review_month CHECK (DAYOFMONTH(month)=1 AND cutoff_date BETWEEN month AND LAST_DAY(month)),
    CONSTRAINT ck_review_state CHECK (state IN ('PREVIEW','PENDING','READY','FROZEN')),
    CONSTRAINT ck_review_period_version CHECK (revision>=0 AND version>=0 AND LENGTH(TRIM(rule_version))>0),
    CONSTRAINT ck_review_period_marks CHECK (JSON_TYPE(source_watermarks)='OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_review_cutover (
    id BIGINT NOT NULL,
    activation_month DATE,
    archive_batch VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DISABLED',
    rule_version VARCHAR(64) NOT NULL DEFAULT '1',
    check_summary JSON,
    version BIGINT NOT NULL DEFAULT 0,
    create_by BIGINT,
    update_by BIGINT,
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT ck_review_single_cutover CHECK (id=1 AND version>=0 AND LENGTH(TRIM(rule_version))>0),
    CONSTRAINT ck_review_cutover_month CHECK (activation_month IS NULL OR DAYOFMONTH(activation_month)=1),
    CONSTRAINT ck_review_cutover_state CHECK (
        state='DISABLED' OR (
            activation_month IS NOT NULL AND archive_batch IS NOT NULL AND LENGTH(TRIM(archive_batch))>0
            AND (state='PREPARING' OR (state='ACTIVE' AND check_summary IS NOT NULL
                AND JSON_TYPE(check_summary)='OBJECT' AND JSON_LENGTH(check_summary)>0))
        )
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO t_review_cutover (id) VALUES (1);
