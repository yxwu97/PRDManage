CREATE TABLE t_legacy_archive_number (
    object_kind VARCHAR(12) CHARACTER SET ascii NOT NULL,
    object_id BIGINT NOT NULL,
    old_no VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    new_serial INT NOT NULL,
    PRIMARY KEY (object_kind, object_id),
    UNIQUE KEY uq_legacy_archive_number (object_kind, old_no),
    CONSTRAINT ck_archive_migration_capacity CHECK (new_serial BETWEEN 1 AND 99999)
) ENGINE=InnoDB;
