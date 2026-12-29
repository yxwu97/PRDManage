-- Existing records (including manual ones) remain in the original category.
ALTER TABLE t_presales_support
    ADD COLUMN workflow_type VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SER01',
    ADD COLUMN proposer_missing BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_support_workflow CHECK (workflow_type IN ('SER01','COM04','BSAL05','SER02')),
    DROP INDEX uq_presales_support_no,
    ADD UNIQUE KEY uq_presales_support_no (workflow_type,support_no),
    ADD UNIQUE KEY uq_support_type (id,workflow_type),
    ADD KEY ix_support_type_updated (workflow_type,update_time,id),
    ADD KEY ix_support_type_status (workflow_type,status,update_time,id);

ALTER TABLE t_presales_oa_source
    ADD COLUMN workflow_type VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SER01',
    DROP INDEX uq_presales_oa_danh,
    ADD UNIQUE KEY uq_presales_oa_danh (workflow_type,danh),
    ADD CONSTRAINT fk_support_source_type FOREIGN KEY (support_id,workflow_type)
        REFERENCES t_presales_support (id,workflow_type);

ALTER TABLE t_presales_oa_sync_config
    DROP CHECK ck_presales_oa_config_singleton,
    ADD COLUMN workflow_type VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SER01',
    ADD UNIQUE KEY uq_support_config_type (workflow_type),
    ADD CONSTRAINT ck_support_config_type CHECK (workflow_type IN ('SER01','COM04','BSAL05','SER02'));

INSERT INTO t_presales_oa_sync_config (id,workflow_type,endpoint_url,start_date,timeout_seconds)
SELECT w.id,w.kind,c.endpoint_url,c.start_date,c.timeout_seconds
FROM t_presales_oa_sync_config c
CROSS JOIN (SELECT 2 AS id,'COM04' AS kind UNION ALL SELECT 3,'BSAL05' UNION ALL SELECT 4,'SER02') w
WHERE c.id=1;

ALTER TABLE t_presales_oa_sync_run
    ADD COLUMN workflow_type VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SER01',
    ADD CONSTRAINT ck_support_run_type CHECK (workflow_type IN ('SER01','COM04','BSAL05','SER02')),
    ADD KEY ix_support_run_type (workflow_type,status,id);
