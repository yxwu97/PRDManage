-- Personal decisions are revision evidence. Shared inputs never receive a deduction override.
CREATE TABLE t_review_adjustment_change (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    month DATE NOT NULL,
    user_id BIGINT NOT NULL,
    indicator VARCHAR(32) NOT NULL,
    source_type VARCHAR(16),
    source_key VARCHAR(160),
    event_key VARCHAR(128),
    operation VARCHAR(24) NOT NULL,
    origin VARCHAR(16) NOT NULL,
    actor_id BIGINT NOT NULL,
    changed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    request_id VARCHAR(96) NOT NULL,
    from_revision BIGINT NOT NULL,
    to_revision BIGINT NOT NULL,
    cutoff_date DATE NOT NULL,
    rule_version VARCHAR(64) NOT NULL,
    fixed_deduction DECIMAL(8,2),
    description VARCHAR(500) NOT NULL,
    before_value JSON,
    after_value JSON,
    FOREIGN KEY(month,user_id) REFERENCES t_review_member(month,user_id),
    UNIQUE KEY uq_adjust_task(month,user_id,indicator,source_type,source_key,to_revision),
    UNIQUE KEY uq_adjust_event(month,user_id,indicator,event_key,to_revision),
    KEY ix_adjust_revision(month,to_revision),
    KEY ix_adjust_history(month,user_id,indicator,changed_at,id),
    CHECK(DAYOFMONTH(month)=1 AND from_revision>0 AND to_revision=from_revision+1
        AND cutoff_date BETWEEN month AND LAST_DAY(month)),
    CHECK(origin IN ('LIST','SHEET') AND CHAR_LENGTH(TRIM(description))>0),
    CHECK((operation='SET' AND fixed_deduction IS NOT NULL AND fixed_deduction>=0)
        OR (operation<>'SET' AND fixed_deduction IS NULL)),
    CHECK((indicator IN ('SUPPORT','RD') AND operation IN ('SET','RESTORE')
          AND source_type IS NOT NULL AND source_key IS NOT NULL AND event_key IS NULL
          AND ((indicator='RD' AND source_type='RD_TASK') OR
              (indicator='SUPPORT' AND source_type IN ('COM04','SER01','BSAL05','BSCM04','SER02'))))
       OR (indicator IN ('STANDARD','TRAINING','MANAGEMENT','CUSTOMER','PROPOSAL')
          AND operation IN ('ADD','EDIT','REMOVE','ZERO','CLEAR_ZERO')
          AND source_type IS NULL AND source_key IS NULL AND event_key IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

ALTER TABLE t_review_task
    ADD COLUMN adjustment_change_id BIGINT,
    ADD COLUMN effective_deduction DECIMAL(8,2),
    ADD CONSTRAINT ck_review_actual_deduction CHECK(effective_deduction IS NULL OR effective_deduction>=0),
    ADD CONSTRAINT fk_review_task_change FOREIGN KEY(adjustment_change_id) REFERENCES t_review_adjustment_change(id);

ALTER TABLE t_review_event
    ADD COLUMN adjustment_change_id BIGINT,
    ADD COLUMN description VARCHAR(500),
    ADD CONSTRAINT fk_review_event_change FOREIGN KEY(adjustment_change_id) REFERENCES t_review_adjustment_change(id);
