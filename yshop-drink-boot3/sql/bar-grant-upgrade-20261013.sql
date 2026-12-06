-- Additive migration: immutable paid-order entitlement plan and delivery outcome.
-- Does not rewrite existing asset flows, SKU configurations or member balances.
CREATE TABLE IF NOT EXISTS bar_order_grant (
  order_id varchar(32) NOT NULL,
  shop_id bigint NOT NULL,
  user_id bigint NOT NULL,
  plan_json longtext NULL,
  auto_allowed bit NOT NULL DEFAULT 1,
  status varchar(20) NOT NULL,
  last_error varchar(200) NULL,
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (order_id),
  KEY idx_shop_status (shop_id,status)
) ENGINE=InnoDB COMMENT='订单权益快照与发放结果';
