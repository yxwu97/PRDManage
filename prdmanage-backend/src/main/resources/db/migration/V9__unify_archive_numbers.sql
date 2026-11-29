START TRANSACTION;

-- A software product and a hardware product could previously have the same number.
-- Keep the hardware number in that case, since OA references hardware by number.
INSERT INTO t_legacy_archive_number (object_kind, object_id, old_no, new_serial)
WITH archives AS (
    SELECT 'PERSON' kind, 'OA_USER' seq, id, user_no old_no FROM t_user
    UNION ALL SELECT 'HARDWARE', 'OA_HARDWARE', id, product_no FROM t_product
    UNION ALL SELECT 'SOFTWARE', 'OA_HARDWARE', id, product_no FROM t_software_product
    UNION ALL SELECT 'PROJECT', 'OA_PROJECT', id, project_no FROM t_integration_project
), numbered AS (
    SELECT a.*, s.next_value,
           CASE WHEN CHAR_LENGTH(old_no) = 10 AND LEFT(old_no,5) = CAST(s.prefix AS BINARY)
                     AND REGEXP_LIKE(RIGHT(old_no,5), '^[0-9]{5}$', 'c')
                THEN CAST(RIGHT(old_no,5) AS UNSIGNED) ELSE 0 END serial_no,
           ROW_NUMBER() OVER (PARTITION BY seq, old_no ORDER BY kind, id) occurrence_no
    FROM archives a JOIN t_number_sequence s ON s.sequence_key = a.seq
), limits_by_record AS (
    SELECT n.*, GREATEST(next_value, 1 + MAX(serial_no) OVER (PARTITION BY seq)) first_free
    FROM numbered n
)
SELECT kind, id, old_no, first_free + ROW_NUMBER() OVER (PARTITION BY seq ORDER BY kind, id) - 1
FROM limits_by_record WHERE serial_no = 0 OR occurrence_no > 1;

UPDATE t_user u JOIN t_legacy_archive_number h ON h.object_kind='PERSON' AND h.object_id=u.id
SET u.user_no=CONCAT('OA-U-', LPAD(h.new_serial,5,'0')), u.version=u.version+1;
UPDATE t_product p JOIN t_legacy_archive_number h ON h.object_kind='HARDWARE' AND h.object_id=p.id
SET p.product_no=CONCAT('OA-H-', LPAD(h.new_serial,5,'0')), p.version=p.version+1;
UPDATE t_software_product p JOIN t_legacy_archive_number h ON h.object_kind='SOFTWARE' AND h.object_id=p.id
SET p.product_no=CONCAT('OA-H-', LPAD(h.new_serial,5,'0')), p.version=p.version+1;
UPDATE t_integration_project p JOIN t_legacy_archive_number h ON h.object_kind='PROJECT' AND h.object_id=p.id
SET p.project_no=CONCAT('OA-P-', LPAD(h.new_serial,5,'0')), p.version=p.version+1;

UPDATE t_number_sequence s JOIN (
    SELECT 'OA_USER' seq, MAX(CAST(RIGHT(user_no,5) AS UNSIGNED)) last_no FROM t_user
    UNION ALL SELECT 'OA_PROJECT', MAX(CAST(RIGHT(project_no,5) AS UNSIGNED)) FROM t_integration_project
    UNION ALL SELECT 'OA_HARDWARE', GREATEST(
        COALESCE((SELECT MAX(CAST(RIGHT(product_no,5) AS UNSIGNED)) FROM t_product),0),
        COALESCE((SELECT MAX(CAST(RIGHT(product_no,5) AS UNSIGNED)) FROM t_software_product),0))
) m ON s.sequence_key=m.seq
SET s.next_value=GREATEST(s.next_value, COALESCE(m.last_no,0)+1), s.update_time=UTC_TIMESTAMP(3);

COMMIT;
