-- #033 酒馆余额充值开放（2026-11-20）
-- 金额全链路分运算；out_trade_no 前缀 RC（回调分发依据）；入账幂等以单状态 + transaction_id 双保险。
CREATE TABLE IF NOT EXISTS yshop_recharge_order (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  out_trade_no VARCHAR(64) NOT NULL COMMENT '商户单号 RC+id（微信侧唯一）',
  uid BIGINT NOT NULL COMMENT '会员编号',
  amount_fen BIGINT NOT NULL COMMENT '充值金额(分)',
  status VARCHAR(16) NOT NULL DEFAULT 'CREATED' COMMENT 'CREATED/PAID/CLOSED',
  transaction_id VARCHAR(64) NULL COMMENT '微信支付单号',
  paid_time DATETIME(3) NULL,
  creator VARCHAR(64) NULL DEFAULT '',
  create_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),
  updater VARCHAR(64) NULL DEFAULT '',
  update_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  deleted BIT(1) NOT NULL DEFAULT b'0',
  UNIQUE KEY uk_recharge_out_no (out_trade_no),
  KEY idx_recharge_uid (uid, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '酒馆余额充值单';

-- 回滚段：
-- DROP TABLE IF EXISTS yshop_recharge_order;
