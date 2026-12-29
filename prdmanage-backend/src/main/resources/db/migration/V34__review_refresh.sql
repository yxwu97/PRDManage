-- The period is optional until the first complete publication.
CREATE TABLE t_review_refresh (
    month DATE PRIMARY KEY,
    attempt_seq BIGINT NOT NULL DEFAULT 0,
    state VARCHAR(16) NOT NULL DEFAULT 'WAITING',
    started_at DATETIME(3),
    checked_at DATETIME(3),
    published_at DATETIME(3),
    published_revision BIGINT,
    last_success_at DATETIME(3),
    reason_code VARCHAR(64),
    retry_at DATETIME(3),
    CHECK (DAYOFMONTH(month)=1 AND attempt_seq>=0),
    CHECK (state IN ('WAITING','RUNNING','CURRENT','BLOCKED','FAILED')),
    CHECK (published_revision IS NULL OR published_revision>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE t_review_refresh_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    month DATE NOT NULL,
    attempt_seq BIGINT NOT NULL,
    trigger_kind VARCHAR(16) NOT NULL,
    old_revision BIGINT,
    new_revision BIGINT,
    cutoff_date DATE NOT NULL,
    rule_version VARCHAR(64) NOT NULL,
    started_at DATETIME(3) NOT NULL,
    finished_at DATETIME(3) NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    reason_code VARCHAR(64),
    failure_count BIGINT NOT NULL DEFAULT 0,
    last_failed_at DATETIME(3),
    UNIQUE KEY uq_review_refresh_attempt(month,attempt_seq),
    KEY ix_review_refresh_time(month,finished_at),
    FOREIGN KEY(month) REFERENCES t_review_refresh(month),
    CHECK (DAYOFMONTH(month)=1 AND attempt_seq>0 AND cutoff_date BETWEEN month AND LAST_DAY(month)),
    CHECK (outcome IN ('PUBLISHED','BLOCKED','FAILED')),
    CHECK ((outcome='FAILED' AND failure_count>0 AND last_failed_at IS NOT NULL)
        OR (outcome<>'FAILED' AND failure_count=0 AND last_failed_at IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
