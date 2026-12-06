-- #021 未支付订单软取消：新增 cancel_status 列（0=正常，1=已取消）。
-- 目的：取消/超时后保留订单行用于对客展示「已取消」，同时带 paid=0 条件更新防止误杀刚支付成功的单。
-- 注意：重复执行会报 Duplicate column 'cancel_status'，属预期（幂等性由应用侧 markCancelled 保证）。
-- 适用：候选库与正式库均需执行一次；新环境初始化后亦需执行。
ALTER TABLE yshop_store_order
    ADD COLUMN cancel_status TINYINT NOT NULL DEFAULT 0 COMMENT '取消状态：0=正常，1=已取消（#021）';

-- 显式声明语义（ALTER 的 DEFAULT 已回填历史行，此语句可安全重跑）
UPDATE yshop_store_order SET cancel_status = 0 WHERE cancel_status IS NULL;
