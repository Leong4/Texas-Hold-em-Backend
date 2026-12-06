-- =====================================================================
-- 半价券/折扣券列（批次一后端，加性可重复执行）2026-11-10
-- 设计稿：docs/PLAN_COUPON_DISCOUNT_20261110.md（店主已拍板口径）
-- 目的：券模板扩展优惠方式（满减/折扣）与适用范围（整单/指定商品）；
--      用户券行保存领券时刻的模板快照，结算只读快照不回查模板；
--      订单记录优惠方式便于对账。旧券=满减+整单，行为不变。
-- 前提：yshop_coupon / yshop_coupon_user / yshop_store_order 已存在。
-- 幂等性：列已存在时跳过；未获批准不得执行。
-- =====================================================================
DELIMITER $$
DROP PROCEDURE IF EXISTS upgrade_coupon_discount_20261110$$
CREATE PROCEDURE upgrade_coupon_discount_20261110()
BEGIN
    DECLARE column_count INT DEFAULT 0;

    -- ---------- 券模板 yshop_coupon ----------
    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon'
       AND column_name = 'discount_type';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon`
            ADD COLUMN `discount_type` TINYINT NOT NULL DEFAULT 0
            COMMENT '优惠方式:0=满减(现有行为),1=折扣';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon'
       AND column_name = 'discount_percent';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon`
            ADD COLUMN `discount_percent` INT NULL
            COMMENT '折扣率×100(50=半价),折扣券必填1-99,满减券为0';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon'
       AND column_name = 'max_discount_fen';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon`
            ADD COLUMN `max_discount_fen` INT NOT NULL DEFAULT 0
            COMMENT '单笔优惠封顶(分),0=不封顶';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon'
       AND column_name = 'scope_type';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon`
            ADD COLUMN `scope_type` TINYINT NOT NULL DEFAULT 0
            COMMENT '适用范围:0=整单(不指定商品),1=指定商品';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon'
       AND column_name = 'scope_product_ids';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon`
            ADD COLUMN `scope_product_ids` JSON NULL
            COMMENT '指定商品id数组,scope_type=1时1-50个,整单范围为NULL';
    END IF;

    -- ---------- 用户券行 yshop_coupon_user（领券时模板快照） ----------
    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon_user'
       AND column_name = 'discount_type';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon_user`
            ADD COLUMN `discount_type` TINYINT NULL
            COMMENT '优惠方式快照:0=满减,1=折扣;NULL=迁移前旧券,按满减处理';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon_user'
       AND column_name = 'discount_percent';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon_user`
            ADD COLUMN `discount_percent` INT NULL
            COMMENT '折扣率×100快照(50=半价),折扣券1-99';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon_user'
       AND column_name = 'max_discount_fen';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon_user`
            ADD COLUMN `max_discount_fen` INT NULL
            COMMENT '单笔优惠封顶快照(分),0=不封顶';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon_user'
       AND column_name = 'scope_type';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon_user`
            ADD COLUMN `scope_type` TINYINT NULL
            COMMENT '适用范围快照:0=整单,1=指定商品;NULL=迁移前旧券,按整单处理';
    END IF;

    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_coupon_user'
       AND column_name = 'scope_product_ids';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_coupon_user`
            ADD COLUMN `scope_product_ids` JSON NULL
            COMMENT '指定商品id数组快照,scope_type=1时1-50个';
    END IF;

    -- ---------- 订单 yshop_store_order（优惠方式记录,便于对账） ----------
    SELECT COUNT(*) INTO column_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'yshop_store_order'
       AND column_name = 'discount_type';
    IF column_count = 0 THEN
        ALTER TABLE `yshop_store_order`
            ADD COLUMN `discount_type` TINYINT NULL
            COMMENT '券优惠方式:0=满减,1=折扣;NULL=未使用优惠券';
    END IF;
END$$
CALL upgrade_coupon_discount_20261110()$$
DROP PROCEDURE IF EXISTS upgrade_coupon_discount_20261110$$
DELIMITER ;
