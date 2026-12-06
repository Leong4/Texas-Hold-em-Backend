-- Additive schema change for the persisted payer identity binding.
-- Apply only through the normal reviewed migration process; this file is not auto-run.
DROP PROCEDURE IF EXISTS yshop_order_v3_payer_hash_upgrade;
DELIMITER $$
CREATE PROCEDURE yshop_order_v3_payer_hash_upgrade()
BEGIN
    DECLARE table_count INT DEFAULT 0;
    DECLARE table_engine VARCHAR(32) DEFAULT NULL;
    DECLARE column_count INT DEFAULT 0;
    DECLARE incompatible_column_count INT DEFAULT 0;

    SELECT COUNT(*), MAX(ENGINE)
      INTO table_count, table_engine
      FROM information_schema.TABLES
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'yshop_order_wechat_v3_payment';

    IF table_count <> 1 OR COALESCE(table_engine, '') <> 'InnoDB' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'V3 payer hash migration requires the payment table with InnoDB engine';
    END IF;

    SELECT COUNT(*), COALESCE(SUM(CASE
        WHEN LOWER(DATA_TYPE) <> 'char'
          OR CHARACTER_MAXIMUM_LENGTH <> 64
          OR IS_NULLABLE <> 'YES'
          OR COLUMN_DEFAULT IS NOT NULL
        THEN 1 ELSE 0 END), 0)
      INTO column_count, incompatible_column_count
      FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 'yshop_order_wechat_v3_payment'
       AND COLUMN_NAME = 'payer_openid_hash';

    IF column_count = 0 THEN
        ALTER TABLE yshop_order_wechat_v3_payment
            ADD COLUMN payer_openid_hash CHAR(64) NULL AFTER mch_id;
    ELSEIF incompatible_column_count <> 0 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'V3 payer hash column exists with an incompatible type or nullability';
    END IF;
END$$
DELIMITER ;

CALL yshop_order_v3_payer_hash_upgrade();
DROP PROCEDURE yshop_order_v3_payer_hash_upgrade;
