-- Water-card order payment snapshot. Apply only after review to the selected application schema.
-- Existing orders migrate as CASH; card creation freezes a payable amount and mapped bar shop.
-- Re-running is safe. A present but incompatible column is rejected without being altered.
DELIMITER $$
DROP PROCEDURE IF EXISTS upgrade_order_drink_card_payment_20261018$$
CREATE PROCEDURE upgrade_order_drink_card_payment_20261018()
BEGIN
    DECLARE table_count INT DEFAULT 0;
    DECLARE column_count INT DEFAULT 0;
    DECLARE compatible_count INT DEFAULT 0;

    SELECT COUNT(*) INTO table_count
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_store_order'
       AND table_type = 'BASE TABLE';
    IF table_count <> 1 THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'yshop_store_order must exist before applying water-card payment columns';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_store_order'
       AND column_name = 'pay_asset';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_store_order`
            ADD COLUMN `pay_asset` VARCHAR(16) NOT NULL DEFAULT 'CASH'
                COMMENT '订单资金资产：CASH/DRINK_CARD';
    ELSE
        SELECT COUNT(*) INTO compatible_count
          FROM information_schema.columns
         WHERE table_schema = DATABASE()
           AND table_name = 'yshop_store_order'
           AND column_name = 'pay_asset'
           AND column_type = 'varchar(16)'
           AND is_nullable = 'NO'
           AND column_default = 'CASH';
        IF compatible_count <> 1 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT = 'yshop_store_order.pay_asset exists with an incompatible definition';
        END IF;
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_store_order'
       AND column_name = 'drink_card_tenths_payable';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_store_order`
            ADD COLUMN `drink_card_tenths_payable` BIGINT NULL
                COMMENT '冻结的水卡应付数量(0.1张整数)';
    ELSE
        SELECT COUNT(*) INTO compatible_count
          FROM information_schema.columns
         WHERE table_schema = DATABASE()
           AND table_name = 'yshop_store_order'
           AND column_name = 'drink_card_tenths_payable'
           AND column_type = 'bigint'
           AND is_nullable = 'YES';
        IF compatible_count <> 1 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT = 'yshop_store_order.drink_card_tenths_payable exists with an incompatible definition';
        END IF;
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_store_order'
       AND column_name = 'drink_card_shop_id';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_store_order`
            ADD COLUMN `drink_card_shop_id` BIGINT NULL
                COMMENT '创建时冻结的bar门店ID';
    ELSE
        SELECT COUNT(*) INTO compatible_count
          FROM information_schema.columns
         WHERE table_schema = DATABASE()
           AND table_name = 'yshop_store_order'
           AND column_name = 'drink_card_shop_id'
           AND column_type = 'bigint'
           AND is_nullable = 'YES';
        IF compatible_count <> 1 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT = 'yshop_store_order.drink_card_shop_id exists with an incompatible definition';
        END IF;
    END IF;
END$$
CALL upgrade_order_drink_card_payment_20261018()$$
DROP PROCEDURE upgrade_order_drink_card_payment_20261018$$
DELIMITER ;
