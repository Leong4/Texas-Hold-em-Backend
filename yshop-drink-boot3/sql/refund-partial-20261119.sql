-- 部分退款能力迁移（#B 2026-11-19）
-- 1) 订单表累计成功退款金额（展示与口径核对用；可退余额以退款事实表聚合为准）
ALTER TABLE yshop_store_order
  ADD COLUMN refunded_fen BIGINT NOT NULL DEFAULT 0 COMMENT '累计成功退款金额(分)' AFTER refund_price;

-- 2) 退款审计表：微信 V3 与水卡退款统一记录（操作人/原因/金额/微信退款单号/结果）
CREATE TABLE IF NOT EXISTS yshop_store_order_refund_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id VARCHAR(64) NOT NULL COMMENT '订单号(store_order.order_id)',
  order_pk BIGINT NULL COMMENT '订单主键',
  out_refund_no VARCHAR(64) NULL COMMENT '退款单号(微信为 out_refund_no)',
  channel VARCHAR(32) NOT NULL COMMENT '渠道 WECHAT_V3/DRINK_CARD',
  refund_amount_fen BIGINT NOT NULL COMMENT '本次退款金额(分)',
  amount_total_fen BIGINT NULL COMMENT '订单实付(分)',
  refund_reason VARCHAR(64) NOT NULL COMMENT '退款原因',
  refund_reason_remark VARCHAR(255) NULL COMMENT '退款备注',
  operator_admin_id BIGINT NULL COMMENT '操作人管理员编号',
  operator_name VARCHAR(64) NULL COMMENT '操作人姓名',
  status VARCHAR(32) NOT NULL COMMENT 'SUBMITTED/SUCCEEDED/FAILED/MANUAL_REVIEW_REQUIRED',
  wechat_refund_id VARCHAR(64) NULL COMMENT '微信退款单号',
  result_msg VARCHAR(255) NULL COMMENT '结果说明',
  tenant_id BIGINT NOT NULL DEFAULT 1,
  creator VARCHAR(64) DEFAULT '',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT '',
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT(1) NOT NULL DEFAULT b'0',
  KEY idx_refund_log_order_id (order_id),
  KEY idx_refund_log_out_no (out_refund_no),
  KEY idx_refund_log_time (create_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '订单退款审计记录';

-- 3) 按钮权限点：order:store-order:refund（挂在订单管理 update 按钮同级）
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name,
                         status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
SELECT '订单退款', 'order:store-order:refund', 3, 6,
       (SELECT parent_id FROM system_menu WHERE permission = 'order:store-order:update' AND type = 3 AND deleted = b'0' LIMIT 1),
       '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM system_menu WHERE permission = 'order:store-order:refund' AND type = 3 AND deleted = b'0');

-- 4) 角色授权：与 order:store-order:update 同批角色授予退款权限（幂等）
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT DISTINCT rm.role_id,
       (SELECT id FROM system_menu WHERE permission = 'order:store-order:refund' AND type = 3 AND deleted = b'0' LIMIT 1),
       '1', NOW(), '1', NOW(), b'0', rm.tenant_id
FROM system_role_menu rm
JOIN system_menu m ON m.id = rm.menu_id AND m.permission = 'order:store-order:update' AND m.deleted = b'0'
WHERE (SELECT id FROM system_menu WHERE permission = 'order:store-order:refund' AND type = 3 AND deleted = b'0' LIMIT 1) IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM system_role_menu x
                  WHERE x.role_id = rm.role_id
                    AND x.menu_id = (SELECT id FROM system_menu WHERE permission = 'order:store-order:refund' AND type = 3 AND deleted = b'0' LIMIT 1)
                    AND x.deleted = b'0');
