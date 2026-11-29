ALTER TABLE t_issue
    ADD COLUMN custom_integration_type VARCHAR(120),
    ADD COLUMN oa_task_type VARCHAR(120),
    ADD COLUMN code_or_structure_change VARCHAR(120),
    ADD COLUMN operations_self_handling VARCHAR(120),
    ADD COLUMN required_completion_date DATE;

ALTER TABLE t_issue_oa_source
    ADD COLUMN mapping_version SMALLINT UNSIGNED NOT NULL DEFAULT 1,
    ADD COLUMN mapping_values JSON;

CREATE INDEX ix_integration_project_name ON t_integration_project (name);
CREATE INDEX ix_product_name ON t_product (name);
CREATE INDEX ix_device_model_no ON t_device_model (model_no);
CREATE INDEX ix_user_name ON t_user (display_name, id);

INSERT INTO t_dictionary_item (dictionary_id, item_code, label, status, sort_order, create_time, update_time)
SELECT d.id, 'OA_UNCLASSIFIED', 'OA 待分类', 'ACTIVE', 50, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)
FROM t_dictionary d
WHERE d.dict_code = 'CUSTOMER_TYPE'
  AND NOT EXISTS (
      SELECT 1 FROM t_dictionary_item i WHERE i.dictionary_id = d.id AND i.item_code = 'OA_UNCLASSIFIED'
  );
