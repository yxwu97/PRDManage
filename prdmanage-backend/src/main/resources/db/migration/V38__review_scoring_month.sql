-- An explicit opt-in only. Never change existing sheets, facts or old rule versions.
ALTER TABLE t_review_cutover
    ADD COLUMN scoring_from_month DATE NULL COMMENT '个人分与组长平均规则经确认的启用月',
    ADD CONSTRAINT ck_review_scoring_month CHECK (scoring_from_month IS NULL OR DAYOFMONTH(scoring_from_month)=1);
