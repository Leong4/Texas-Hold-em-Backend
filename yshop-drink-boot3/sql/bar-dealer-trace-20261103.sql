-- BAR-002/003 additive event history. This is a phase-two candidate migration;
-- this change does not execute it against a live database.
--
-- Read-only compatibility preflight: inspect a same-name object before applying.
-- Expected result before a fresh install: zero rows. If rows exist, compare every
-- column and index with the definition below; stop on any mismatch. This migration
-- intentionally has no IF NOT EXISTS, so an unknown pre-existing table fails closed.
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, ORDINAL_POSITION
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bar_tournament_event'
ORDER BY ORDINAL_POSITION;
SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME
FROM INFORMATION_SCHEMA.STATISTICS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bar_tournament_event'
ORDER BY INDEX_NAME, SEQ_IN_INDEX;

CREATE TABLE `bar_tournament_event` (
  `id`               bigint       NOT NULL AUTO_INCREMENT COMMENT '事件编号',
  `shop_id`          bigint       NOT NULL COMMENT '门店编号',
  `table_id`         bigint       NULL COMMENT '桌号',
  `tournament_id`    bigint       NOT NULL COMMENT '赛事编号',
  `event_type`       varchar(24)  NOT NULL COMMENT 'HANDOFF/SUBMITTED/REJECTED/APPROVED',
  `actor_type`       varchar(12)  NOT NULL COMMENT 'MEMBER/ADMIN',
  `actor_id`         bigint       NOT NULL COMMENT '服务端认证主体编号',
  `from_duty_id`     bigint       NULL COMMENT '交接前在岗记录',
  `to_duty_id`       bigint       NULL COMMENT '交接后在岗记录',
  `related_revision` varchar(96)  NULL COMMENT '审批决定对应的提交版本',
  `snapshot_json`    mediumtext   NOT NULL COMMENT '不可变业务快照，仅含ID与名次',
  `creator`          varchar(64)  NULL DEFAULT '',
  `create_time`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`          varchar(64)  NULL DEFAULT '',
  `update_time`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`          bit(1)       NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_bar_tournament_event_handoff` (`event_type`, `tournament_id`, `to_duty_id`),
  KEY `idx_bar_tournament_event_revision` (`tournament_id`, `event_type`, `id`),
  KEY `idx_bar_tournament_event_shop_table` (`shop_id`, `table_id`, `id`)
) ENGINE=InnoDB COMMENT='赛事荷官交接与结算审批追加事件';

-- Read-only postflight: verify the created columns and indexes against this definition.
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, ORDINAL_POSITION
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bar_tournament_event'
ORDER BY ORDINAL_POSITION;
SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME
FROM INFORMATION_SCHEMA.STATISTICS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'bar_tournament_event'
ORDER BY INDEX_NAME, SEQ_IN_INDEX;

-- Rollback boundary: revert application code only and retain this table and its events.
-- Do not DROP or TRUNCATE the event table as part of a code rollback.
