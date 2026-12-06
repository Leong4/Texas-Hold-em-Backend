-- Permanent authenticated order-create idempotency. Apply to the selected application schema.
-- Re-running is safe; an incompatible table with this name is rejected without being altered.
DELIMITER $$
DROP PROCEDURE IF EXISTS upgrade_order_create_idempotency_20261017$$
CREATE PROCEDURE upgrade_order_create_idempotency_20261017()
BEGIN
    DECLARE table_count INT DEFAULT 0;
    DECLARE engine_count INT DEFAULT 0;
    DECLARE valid_column_count INT DEFAULT 0;
    DECLARE total_column_count INT DEFAULT 0;
    DECLARE scope_index_count INT DEFAULT 0;
    DECLARE primary_index_count INT DEFAULT 0;
    DECLARE unique_index_count INT DEFAULT 0;

    SELECT COUNT(*) INTO table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_order_create_request'
       AND table_type = 'BASE TABLE';

    IF table_count = 0 THEN
        CREATE TABLE yshop_order_create_request (
            id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
            tenant_id BIGINT NOT NULL,
            uid BIGINT UNSIGNED NOT NULL,
            request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            intent_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
            order_id VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
            PRIMARY KEY (id),
            UNIQUE KEY uk_order_create_scope (tenant_id, uid, request_id)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci
          COMMENT='Permanent app order-create request mapping';
    ELSE
        SELECT COUNT(*) INTO engine_count
          FROM information_schema.tables
         WHERE table_schema = DATABASE()
           AND table_name = 'yshop_order_create_request'
           AND engine = 'InnoDB';

        SELECT COUNT(*) INTO total_column_count
          FROM information_schema.columns
         WHERE table_schema = DATABASE()
           AND table_name = 'yshop_order_create_request';

        SELECT COUNT(*) INTO valid_column_count
          FROM information_schema.columns
         WHERE table_schema = DATABASE()
           AND table_name = 'yshop_order_create_request'
           AND (
                (column_name = 'id' AND column_type = 'bigint unsigned' AND is_nullable = 'NO'
                    AND extra LIKE '%auto_increment%')
             OR (column_name = 'tenant_id' AND column_type = 'bigint' AND is_nullable = 'NO')
             OR (column_name = 'uid' AND column_type = 'bigint unsigned' AND is_nullable = 'NO')
             OR (column_name = 'request_id' AND column_type = 'varchar(64)' AND is_nullable = 'NO'
                    AND character_set_name = 'ascii' AND collation_name = 'ascii_bin')
             OR (column_name = 'intent_hash' AND column_type = 'char(64)' AND is_nullable = 'NO'
                    AND character_set_name = 'ascii' AND collation_name = 'ascii_bin')
             OR (column_name = 'order_id' AND column_type = 'varchar(32)' AND is_nullable = 'YES'
                    AND character_set_name = 'ascii' AND collation_name = 'ascii_bin')
           );

        SELECT COUNT(*) INTO scope_index_count
          FROM (
                SELECT index_name, MIN(non_unique) AS non_unique,
                       MAX(sub_part IS NOT NULL) AS has_prefix,
                       GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',') AS index_columns
                  FROM information_schema.statistics
                 WHERE table_schema = DATABASE()
                   AND table_name = 'yshop_order_create_request'
                   AND index_name = 'uk_order_create_scope'
                 GROUP BY index_name
          ) AS scope_index
         WHERE non_unique = 0
           AND has_prefix = 0 AND index_columns = 'tenant_id,uid,request_id';

        SELECT COUNT(*) INTO primary_index_count
          FROM (
                SELECT index_name,
                       GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',') AS index_columns
                  FROM information_schema.statistics
                 WHERE table_schema = DATABASE()
                   AND table_name = 'yshop_order_create_request'
                   AND index_name = 'PRIMARY'
                 GROUP BY index_name
          ) AS primary_index
         WHERE index_columns = 'id';

        SELECT COUNT(DISTINCT index_name) INTO unique_index_count
          FROM information_schema.statistics
         WHERE table_schema = DATABASE()
           AND table_name = 'yshop_order_create_request'
           AND non_unique = 0;

        IF engine_count <> 1 OR total_column_count <> 6 OR valid_column_count <> 6
           OR scope_index_count <> 1 OR primary_index_count <> 1 OR unique_index_count <> 2 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT = 'yshop_order_create_request exists with an incompatible schema or unique-key contract';
        END IF;
    END IF;
END$$
CALL upgrade_order_create_idempotency_20261017()$$
DROP PROCEDURE upgrade_order_create_idempotency_20261017$$
DELIMITER ;
