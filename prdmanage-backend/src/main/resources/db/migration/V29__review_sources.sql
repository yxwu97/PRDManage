CREATE TABLE t_review_source_guard (
    id TINYINT PRIMARY KEY,
    CHECK (id = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO t_review_source_guard(id) VALUES(1);

ALTER TABLE t_review_oa_fact ADD COLUMN source_title VARCHAR(512);
ALTER TABLE t_review_input ADD COLUMN business_no VARCHAR(160);

CREATE TABLE t_review_rd_difference (
    month DATE NOT NULL,
    task_id BIGINT NOT NULL,
    observed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY(month,task_id),
    FOREIGN KEY(month) REFERENCES t_review_period(month)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
