CREATE TABLE t_review_write_request (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    actor_id BIGINT NOT NULL,
    action VARCHAR(32) NOT NULL,
    target_key VARCHAR(128) NOT NULL,
    request_id VARCHAR(96) NOT NULL,
    payload_digest CHAR(64) NOT NULL,
    state VARCHAR(16) NOT NULL,
    result_ref JSON,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_review_request(actor_id,action,target_key,request_id),
    CHECK (state IN ('PROCESSING','SUCCEEDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
