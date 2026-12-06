-- =====================================================================
-- bar_shop 结算映射列（加性，可重复执行）2026-10-17
-- 目的：bar 域门店主键与商城域 yshop_store_shop 主键是两套编号；
--       /product/products 与 /order/create 只认商城域 shop_id。
--       本列由管理员显式配置"同一物理门店"的映射；NULL=未配置，
--       菜单加载与下单交接均 fail-closed 阻断，不得按店名猜测。
-- 前提：bar_shop 表已存在（bar-schema.sql）。
-- 幂等性：列已存在时跳过；与预期不兼容的既有列不修改。
-- =====================================================================
DELIMITER $$
DROP PROCEDURE IF EXISTS upgrade_bar_shop_mall_mapping_20261017$$
CREATE PROCEDURE upgrade_bar_shop_mall_mapping_20261017()
BEGIN
    DECLARE column_count INT DEFAULT 0;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'bar_shop'
       AND column_name = 'mall_shop_id';

    IF column_count = 0 THEN
        ALTER TABLE `bar_shop`
            ADD COLUMN `mall_shop_id` BIGINT NULL
            COMMENT '结算映射：商城域yshop_store_shop主键；NULL=未配置，菜单与下单交接阻断';
    END IF;
END$$
CALL upgrade_bar_shop_mall_mapping_20261017()$$
DROP PROCEDURE IF EXISTS upgrade_bar_shop_mall_mapping_20261017$$
DELIMITER ;

-- 配置示例（确认同一物理门店的主键对应关系后，由管理员执行，不要凭店名猜测）：
-- UPDATE `bar_shop` SET `mall_shop_id` = <商城域yshop_store_shop主键> WHERE `id` = <bar域门店主键>;
