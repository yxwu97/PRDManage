CREATE TABLE t_product (
    id BIGINT NOT NULL AUTO_INCREMENT,
    product_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    maintainer_id BIGINT,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_product_no (product_no),
    KEY ix_product_maintainer (maintainer_id),
    CONSTRAINT fk_product_maintainer FOREIGN KEY (maintainer_id) REFERENCES t_user (id),
    CONSTRAINT ck_product_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_device_model (
    id BIGINT NOT NULL AUTO_INCREMENT,
    product_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    model_no VARCHAR(100) COLLATE utf8mb4_bin NOT NULL,
    internal_model_no VARCHAR(100) COLLATE utf8mb4_bin,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    released_on DATE,
    discontinued_on DATE,
    thumbnail_image_id BIGINT,
    maintainer_id BIGINT,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_device_model_product_no (product_id, model_no),
    KEY ix_device_model_product_status_update (product_id, status, update_time, id),
    KEY ix_device_model_thumbnail (id, thumbnail_image_id),
    KEY ix_device_model_maintainer (maintainer_id),
    CONSTRAINT fk_device_model_product FOREIGN KEY (product_id) REFERENCES t_product (id),
    CONSTRAINT fk_device_model_maintainer FOREIGN KEY (maintainer_id) REFERENCES t_user (id),
    CONSTRAINT ck_device_model_status CHECK (status IN ('UNRELEASED', 'ON_SALE', 'END_OF_PRODUCTION', 'OFF_SALE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_device_image (
    id BIGINT NOT NULL AUTO_INCREMENT,
    device_model_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    width_px INT NOT NULL,
    height_px INT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_device_image_model_id (device_model_id, id),
    UNIQUE KEY uq_device_image_file (file_id),
    KEY ix_device_image_model_sort (device_model_id, sort_order, id),
    CONSTRAINT fk_device_image_model FOREIGN KEY (device_model_id) REFERENCES t_device_model (id),
    CONSTRAINT fk_device_image_file FOREIGN KEY (file_id) REFERENCES t_file (id),
    CONSTRAINT ck_device_image_size CHECK (width_px > 0 AND height_px > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE t_device_model
    ADD CONSTRAINT fk_device_model_thumbnail FOREIGN KEY (id, thumbnail_image_id)
        REFERENCES t_device_image (device_model_id, id);

CREATE TABLE t_software_product (
    id BIGINT NOT NULL AUTO_INCREMENT,
    product_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    software_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    tech_architecture TEXT,
    current_version_id BIGINT,
    maintainer_id BIGINT,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_software_product_no (product_no),
    KEY ix_software_product_status_update (status, update_time, id),
    KEY ix_software_product_current_version (id, current_version_id),
    KEY ix_software_product_maintainer (maintainer_id),
    CONSTRAINT fk_software_product_maintainer FOREIGN KEY (maintainer_id) REFERENCES t_user (id),
    CONSTRAINT ck_software_product_type CHECK (software_type IN ('EMBEDDED', 'PLATFORM', 'INTEGRATION_SERVICE')),
    CONSTRAINT ck_software_product_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_software_version (
    id BIGINT NOT NULL AUTO_INCREMENT,
    software_product_id BIGINT NOT NULL,
    version_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    released_on DATE,
    changes TEXT,
    important_notice TEXT,
    database_requirement VARCHAR(255),
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_software_version_product_no (software_product_id, version_no),
    UNIQUE KEY uq_software_version_product_id (software_product_id, id),
    CONSTRAINT fk_software_version_product FOREIGN KEY (software_product_id) REFERENCES t_software_product (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE t_software_product
    ADD CONSTRAINT fk_software_product_current_version FOREIGN KEY (id, current_version_id)
        REFERENCES t_software_version (software_product_id, id);

CREATE TABLE t_device_version_compatibility (
    device_model_id BIGINT NOT NULL,
    software_version_id BIGINT NOT NULL,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    PRIMARY KEY (device_model_id, software_version_id),
    KEY ix_device_compatibility_version_model (software_version_id, device_model_id),
    CONSTRAINT fk_device_compatibility_model FOREIGN KEY (device_model_id) REFERENCES t_device_model (id),
    CONSTRAINT fk_device_compatibility_version FOREIGN KEY (software_version_id) REFERENCES t_software_version (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_integration_project (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    customer_type_item_id BIGINT NOT NULL,
    project_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    partner_name VARCHAR(120),
    province VARCHAR(40),
    city VARCHAR(40),
    address VARCHAR(255),
    longitude DECIMAL(10,7),
    latitude DECIMAL(9,7),
    manager_id BIGINT,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    accepted_on DATE,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    archived_at DATETIME(3),
    archived_by BIGINT,
    PRIMARY KEY (id),
    UNIQUE KEY uq_integration_project_no (project_no),
    KEY ix_integration_project_archive_status (archived_at, status, update_time, id),
    KEY ix_integration_project_region (province, city, archived_at, id),
    KEY ix_integration_project_partner (partner_name, archived_at, id),
    KEY ix_integration_project_customer_type (customer_type_item_id),
    KEY ix_integration_project_manager (manager_id),
    KEY ix_integration_project_archiver (archived_by),
    CONSTRAINT fk_integration_project_customer_type FOREIGN KEY (customer_type_item_id) REFERENCES t_dictionary_item (id),
    CONSTRAINT fk_integration_project_manager FOREIGN KEY (manager_id) REFERENCES t_user (id),
    CONSTRAINT fk_integration_project_archiver FOREIGN KEY (archived_by) REFERENCES t_user (id),
    CONSTRAINT ck_integration_project_type CHECK (project_type IN ('LIBRARY', 'ARCHIVE', 'FIXED_ASSET', 'OTHER')),
    CONSTRAINT ck_integration_project_status CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'ACCEPTED', 'TERMINATED')),
    CONSTRAINT ck_integration_project_acceptance CHECK (status <> 'ACCEPTED' OR accepted_on IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_integration_contact (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    job_title VARCHAR(100),
    department_name VARCHAR(100),
    phone VARCHAR(32),
    email VARCHAR(254),
    office_address VARCHAR(255),
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY ix_integration_contact_project (project_id, id),
    CONSTRAINT fk_integration_contact_project FOREIGN KEY (project_id) REFERENCES t_integration_project (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_installed_device (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_id BIGINT NOT NULL,
    device_model_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    location VARCHAR(255),
    customization TEXT,
    installed_on DATE,
    serial_no VARCHAR(100) COLLATE utf8mb4_bin,
    ip_addresses JSON NOT NULL DEFAULT (JSON_ARRAY()),
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    warranty_duration INT,
    warranty_unit VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin DEFAULT 'MONTH',
    warranty_rule_source VARCHAR(64),
    warranty_expires_on DATE,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY ix_installed_device_project (project_id, id),
    KEY ix_installed_device_model_project (device_model_id, project_id, id),
    KEY ix_installed_device_serial (serial_no),
    CONSTRAINT fk_installed_device_project FOREIGN KEY (project_id) REFERENCES t_integration_project (id),
    CONSTRAINT fk_installed_device_model FOREIGN KEY (device_model_id) REFERENCES t_device_model (id),
    CONSTRAINT ck_installed_device_status CHECK (status IN ('ACTIVE', 'DISABLED')),
    CONSTRAINT ck_installed_device_ips CHECK (JSON_TYPE(ip_addresses) = 'ARRAY'),
    CONSTRAINT ck_installed_device_warranty_duration CHECK (warranty_duration > 0),
    CONSTRAINT ck_installed_device_warranty_unit CHECK (warranty_unit IN ('DAY', 'MONTH', 'YEAR'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_integration_task (
    id BIGINT NOT NULL AUTO_INCREMENT,
    project_id BIGINT NOT NULL,
    task_no VARCHAR(64) COLLATE utf8mb4_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    owner_id BIGINT,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    planned_start_date DATE,
    planned_end_date DATE,
    actual_start_date DATE,
    actual_end_date DATE,
    deliverable TEXT,
    description TEXT,
    create_time DATETIME(3) NOT NULL,
    update_time DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_integration_task_project_no (project_id, task_no),
    KEY ix_integration_task_project_status_update (project_id, status, update_time, id),
    KEY ix_integration_task_owner_status (owner_id, status, id),
    CONSTRAINT fk_integration_task_project FOREIGN KEY (project_id) REFERENCES t_integration_project (id),
    CONSTRAINT fk_integration_task_owner FOREIGN KEY (owner_id) REFERENCES t_user (id),
    CONSTRAINT ck_integration_task_status CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT ck_integration_task_planned_dates CHECK (planned_start_date <= planned_end_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_integration_task_attachment (
    task_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    create_time DATETIME(3) NOT NULL,
    PRIMARY KEY (task_id, file_id),
    UNIQUE KEY uq_integration_task_attachment_file (file_id),
    CONSTRAINT fk_integration_task_attachment_task FOREIGN KEY (task_id) REFERENCES t_integration_task (id),
    CONSTRAINT fk_integration_task_attachment_file FOREIGN KEY (file_id) REFERENCES t_file (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE t_issue
    ADD COLUMN integration_project_id BIGINT,
    ADD COLUMN product_id BIGINT,
    ADD COLUMN device_model_id BIGINT,
    ADD COLUMN software_product_id BIGINT,
    ADD KEY ix_issue_integration_project_update (integration_project_id, update_time, id),
    ADD KEY ix_issue_product_update (product_id, update_time, id),
    ADD KEY ix_issue_device_model_update (device_model_id, update_time, id),
    ADD KEY ix_issue_software_product_update (software_product_id, update_time, id),
    ADD CONSTRAINT fk_issue_integration_project FOREIGN KEY (integration_project_id) REFERENCES t_integration_project (id),
    ADD CONSTRAINT fk_issue_product FOREIGN KEY (product_id) REFERENCES t_product (id),
    ADD CONSTRAINT fk_issue_device_model FOREIGN KEY (device_model_id) REFERENCES t_device_model (id),
    ADD CONSTRAINT fk_issue_software_product FOREIGN KEY (software_product_id) REFERENCES t_software_product (id);

START TRANSACTION;

-- A site may have configured customer types in the existing dictionary UI.
INSERT INTO t_dictionary (dict_code, name, status, create_time, update_time)
SELECT 'CUSTOMER_TYPE', '客户类型', 'ACTIVE', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
WHERE NOT EXISTS (SELECT 1 FROM t_dictionary WHERE dict_code = 'CUSTOMER_TYPE');

INSERT INTO t_dictionary_item (dictionary_id, item_code, label, status, sort_order, create_time, update_time)
SELECT d.id, i.item_code, i.label, 'ACTIVE', i.sort_order, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM t_dictionary d
CROSS JOIN (
    SELECT 'UNIVERSITY' AS item_code, '高校馆' AS label, 10 AS sort_order
    UNION ALL SELECT 'PUBLIC', '公共馆', 20
    UNION ALL SELECT 'K12', 'K12', 30
    UNION ALL SELECT 'ENTERPRISE', '企业', 40
) i
WHERE d.dict_code = 'CUSTOMER_TYPE'
  AND NOT EXISTS (
      SELECT 1 FROM t_dictionary_item ex WHERE ex.dictionary_id = d.id AND ex.item_code = i.item_code
  )
ORDER BY i.sort_order;

COMMIT;
