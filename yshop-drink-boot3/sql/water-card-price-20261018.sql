-- =====================================================================
-- 水卡兑换价列（方案一批A，加性可重复执行）2026-10-18
-- 目的：管理员按SKU配置水卡兑换单价（0.1张整数）；NULL=该SKU不支持水卡。
--      顾客端"兑换范围"= 配了价的SKU集合；未配置商品在水卡支付链路fail-closed。
-- 前提：yshop_store_product_attr_value 已存在。
-- 幂等性：列已存在时跳过；未获批准不得执行。
-- =====================================================================
DELIMITER $$
DROP PROCEDURE IF EXISTS upgrade_water_card_price_20261018$$
CREATE PROCEDURE upgrade_water_card_price_20261018()
BEGIN
    DECLARE column_count INT DEFAULT 0;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_store_product_attr_value'
       AND column_name = 'drink_card_price_tenths';

    IF column_count = 0 THEN
        ALTER TABLE `yshop_store_product_attr_value`
            ADD COLUMN `drink_card_price_tenths` INT NULL
            COMMENT '水卡兑换单价(0.1张整数)；NULL=不支持水卡支付';
    END IF;
END$$
CALL upgrade_water_card_price_20261018()$$
DROP PROCEDURE IF EXISTS upgrade_water_card_price_20261018$$
DELIMITER ;
