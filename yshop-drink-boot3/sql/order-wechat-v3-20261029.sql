-- Additive, opt-in WeChat Pay V3 transaction and refund records.
-- Apply only after review and backup; this file is never run against the live database in this task.
CREATE TABLE IF NOT EXISTS `yshop_order_wechat_v3_payment` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_id` VARCHAR(32) NOT NULL,
  `out_trade_no` VARCHAR(32) NOT NULL,
  `app_id` VARCHAR(64) NOT NULL,
  `mch_id` VARCHAR(32) NOT NULL,
  `amount_fen` BIGINT NOT NULL,
  `currency` VARCHAR(8) NOT NULL,
  `status` VARCHAR(32) NOT NULL,
  `expires_at` DATETIME(3) NOT NULL,
  `transaction_id` VARCHAR(64) NULL,
  `jsapi_parameters` TEXT NULL,
  `success_time` DATETIME(3) NULL,
  `next_query_at` DATETIME(3) NULL,
  `query_attempts` INT NOT NULL DEFAULT 0,
  `last_error_code` VARCHAR(64) NULL,
  `create_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `update_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_wechat_v3_payment_order` (`order_id`),
  UNIQUE KEY `uk_order_wechat_v3_payment_out_trade` (`out_trade_no`),
  UNIQUE KEY `uk_order_wechat_v3_payment_transaction` (`transaction_id`),
  KEY `idx_order_wechat_v3_payment_query` (`status`, `next_query_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS `yshop_order_wechat_v3_refund` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `order_id` VARCHAR(32) NOT NULL,
  `out_refund_no` VARCHAR(32) NOT NULL,
  `app_id` VARCHAR(64) NOT NULL,
  `mch_id` VARCHAR(32) NOT NULL,
  `transaction_id` VARCHAR(64) NOT NULL,
  `refund_amount_fen` BIGINT NOT NULL,
  `amount_total_fen` BIGINT NOT NULL,
  `currency` VARCHAR(8) NOT NULL,
  `status` VARCHAR(32) NOT NULL,
  `refund_id` VARCHAR(64) NULL,
  `success_time` DATETIME(3) NULL,
  `next_query_at` DATETIME(3) NULL,
  `query_attempts` INT NOT NULL DEFAULT 0,
  `last_error_code` VARCHAR(64) NULL,
  `create_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `update_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_wechat_v3_refund_out_no` (`out_refund_no`),
  UNIQUE KEY `uk_order_wechat_v3_refund_id` (`refund_id`),
  KEY `idx_order_wechat_v3_refund_order` (`order_id`, `id`),
  KEY `idx_order_wechat_v3_refund_query` (`status`, `next_query_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS `bar_order_refund_reservation` (
  `order_id` VARCHAR(32) NOT NULL,
  `out_refund_no` VARCHAR(32) NOT NULL,
  `status` VARCHAR(32) NOT NULL,
  `original_grant_status` VARCHAR(32) NULL,
  `plan_json` MEDIUMTEXT NULL,
  `assets_reserved` TINYINT(1) NOT NULL DEFAULT 0,
  `last_error` VARCHAR(255) NULL,
  `update_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`order_id`),
  KEY `idx_bar_order_refund_reservation_no` (`out_refund_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
