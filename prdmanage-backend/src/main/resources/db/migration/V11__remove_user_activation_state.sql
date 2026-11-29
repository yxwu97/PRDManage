ALTER TABLE t_user DROP CHECK ck_user_active_password;

UPDATE t_user
SET status = 'ACTIVE', update_time = UTC_TIMESTAMP(3), version = version + 1
WHERE status = 'PENDING_ACTIVATION';

ALTER TABLE t_user
    DROP CHECK ck_user_status,
    ADD CONSTRAINT ck_user_status CHECK (status IN ('ACTIVE', 'DISABLED'));

UPDATE t_user_activation
SET expires_at = UTC_TIMESTAMP(3), update_time = UTC_TIMESTAMP(3)
WHERE used_at IS NULL AND expires_at > UTC_TIMESTAMP(3);
