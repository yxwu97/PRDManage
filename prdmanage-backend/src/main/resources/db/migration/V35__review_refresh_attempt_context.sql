-- Nullable for pre-upgrade attempts. A first publication has no earlier revision.
ALTER TABLE t_review_refresh
    ADD COLUMN attempt_cutoff DATE NULL,
    ADD COLUMN attempt_rule VARCHAR(64) NULL,
    ADD COLUMN attempt_old_revision BIGINT NULL,
    ADD CONSTRAINT ck_review_attempt_cutoff CHECK (attempt_cutoff IS NULL
        OR attempt_cutoff BETWEEN month AND LAST_DAY(month)),
    ADD CONSTRAINT ck_review_attempt_revision CHECK (attempt_old_revision IS NULL OR attempt_old_revision > 0);
