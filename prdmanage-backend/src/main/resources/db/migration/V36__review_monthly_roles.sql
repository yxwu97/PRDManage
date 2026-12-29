-- Existing assignments (including scheduled removals) and signed sheets stay unchanged.
CREATE TABLE t_review_role_change (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    effective_month DATE NOT NULL,
    before_role_id BIGINT,
    after_role_id BIGINT,
    assignment_id BIGINT NOT NULL,
    assignment_version BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    request_id VARCHAR(96) NOT NULL,
    changed_at DATETIME(3) NOT NULL,
    is_preset BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE KEY uq_review_role_change (assignment_id,assignment_version),
    KEY ix_review_role_timeline (user_id,changed_at,id),
    FOREIGN KEY (user_id) REFERENCES t_user(id),
    FOREIGN KEY (actor_id) REFERENCES t_user(id),
    FOREIGN KEY (before_role_id) REFERENCES t_review_role(id),
    FOREIGN KEY (after_role_id) REFERENCES t_review_role(id),
    FOREIGN KEY (assignment_id) REFERENCES t_review_assignment(id),
    CHECK (DAYOFMONTH(effective_month)=1 AND assignment_version>0),
    CHECK (NOT (before_role_id <=> after_role_id)),
    CHECK (is_preset IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

ALTER TABLE t_review_member
    ADD COLUMN in_roster BOOLEAN NOT NULL DEFAULT TRUE,
    ADD CONSTRAINT ck_review_member_in_roster CHECK (in_roster IN (0,1)),
    ADD KEY ix_review_in_roster (month,in_roster,role_id,user_id);

ALTER TABLE t_review_refresh
    ADD COLUMN role_seq BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN applied_role_seq BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_review_role_progress CHECK (applied_role_seq>=0 AND applied_role_seq<=role_seq);
