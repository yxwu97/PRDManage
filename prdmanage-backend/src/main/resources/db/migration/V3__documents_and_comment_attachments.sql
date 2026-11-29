CREATE TABLE t_document (
    id BIGINT NOT NULL AUTO_INCREMENT,
    target_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    category_item_id BIGINT NOT NULL,
    current_version_id BIGINT,
    created_by BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY ix_document_target_update (target_type, target_id, update_time, id),
    KEY ix_document_category_update (category_item_id, update_time, id),
    KEY ix_document_update (update_time, id),
    KEY ix_document_current_version (id, current_version_id),
    CONSTRAINT fk_document_category FOREIGN KEY (category_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT fk_document_creator FOREIGN KEY (created_by) REFERENCES t_user (id),
    CONSTRAINT ck_document_object CHECK (
        target_type IN ('RD_PROJECT', 'RD_TASK', 'ISSUE', 'INTEGRATION_PROJECT', 'INTEGRATION_TASK',
                        'HARDWARE_PRODUCT', 'SOFTWARE_PRODUCT', 'DEVICE_MODEL') AND target_id > 0
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_document_version (
    id BIGINT NOT NULL AUTO_INCREMENT,
    document_id BIGINT NOT NULL,
    version_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    file_id BIGINT NOT NULL,
    description TEXT,
    uploaded_by BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_document_version_no (document_id, version_no),
    UNIQUE KEY uq_document_version_owner (document_id, id),
    UNIQUE KEY uq_document_version_file (file_id),
    KEY ix_document_version_created (document_id, create_time, id),
    CONSTRAINT fk_document_version_document FOREIGN KEY (document_id) REFERENCES t_document (id),
    CONSTRAINT fk_document_version_file FOREIGN KEY (file_id) REFERENCES t_file (id),
    CONSTRAINT fk_document_version_uploader FOREIGN KEY (uploaded_by) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE t_document
    ADD CONSTRAINT fk_document_current_version FOREIGN KEY (id, current_version_id)
        REFERENCES t_document_version (document_id, id);

CREATE TABLE t_document_request (
    actor_id BIGINT NOT NULL,
    client_request_id VARBINARY(64) NOT NULL,
    request_digest BINARY(32) NOT NULL,
    document_id BIGINT,
    version_id BIGINT,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (actor_id, client_request_id),
    KEY ix_document_request_expiry (create_time, actor_id, client_request_id),
    KEY ix_document_request_version (document_id, version_id),
    CONSTRAINT fk_document_request_actor FOREIGN KEY (actor_id) REFERENCES t_user (id),
    CONSTRAINT fk_document_request_document FOREIGN KEY (document_id) REFERENCES t_document (id),
    CONSTRAINT fk_document_request_version FOREIGN KEY (document_id, version_id)
        REFERENCES t_document_version (document_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_comment_attachment (
    comment_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (comment_id, file_id),
    UNIQUE KEY uq_comment_attachment_file (file_id),
    CONSTRAINT fk_comment_attachment_comment FOREIGN KEY (comment_id) REFERENCES t_comment (id),
    CONSTRAINT fk_comment_attachment_file FOREIGN KEY (file_id) REFERENCES t_file (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

START TRANSACTION;

INSERT INTO t_dictionary (dict_code, name, status, create_time, update_time)
SELECT 'DOCUMENT_CATEGORY', '文档分类', 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
WHERE NOT EXISTS (SELECT 1 FROM t_dictionary WHERE dict_code = 'DOCUMENT_CATEGORY');

INSERT INTO t_dictionary_item (dictionary_id, item_code, label, status, sort_order, create_time, update_time)
SELECT d.id, i.item_code, i.label, 'ACTIVE', i.sort_order, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM t_dictionary d
CROSS JOIN (
    SELECT 'DELIVERY' AS item_code, '交付资料' AS label, 10 AS sort_order
    UNION ALL SELECT 'TEST', '测试资料', 20
    UNION ALL SELECT 'ISSUE_ATTACHMENT', '问题附件', 30
    UNION ALL SELECT 'PRODUCT', '产品资料', 40
) i
WHERE d.dict_code = 'DOCUMENT_CATEGORY'
  AND NOT EXISTS (
      SELECT 1 FROM t_dictionary_item ex WHERE ex.dictionary_id = d.id AND ex.item_code = i.item_code
  )
ORDER BY i.sort_order;

COMMIT;
