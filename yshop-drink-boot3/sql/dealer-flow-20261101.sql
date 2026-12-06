-- =====================================================================
-- 发牌员功能 B1 批次：数据模型 + 菜单权限（加性、可重复执行）2026-11-01
-- 依据：docs/DEALER_DECISIONS_20261101.md（正典）、
--       docs/RESEARCH_DEALER_FLOW_20261101.md §3/§5。
-- 内容：四张新表 + bar_tournament 两列两索引 + 菜单 6023-6025 +
--       角色 6001(bar_staff)/super_admin 的幂等菜单绑定。
-- 前提：bar-schema.sql 已执行（bar_tournament/bar_table 已存在）；
--       菜单根 6000 若不存在由本脚本补建。
-- 幂等性：新表 CREATE IF NOT EXISTS；列/索引经 information_schema 判空后
--         ADD；菜单与角色绑定均带存在性守卫，重复执行无副作用。
-- 执行前应备份 system_menu/system_role_menu；本文件不对既有行做改写。
-- =====================================================================

-- ------------------------------------------------ 四张新表（与 bar-schema.sql 同构）
CREATE TABLE IF NOT EXISTS `bar_staff_binding` (
  `id`            bigint      NOT NULL AUTO_INCREMENT COMMENT '绑定编号',
  `shop_id`       bigint      NOT NULL COMMENT '门店编号',
  `user_id`       bigint      NOT NULL COMMENT '会员编号(yshop_user.id，小程序登录主体)',
  `admin_user_id` bigint      NOT NULL COMMENT '员工账号编号(system_users.id，RBAC权限载体)',
  `role_type`     varchar(20) NOT NULL COMMENT '角色 DEALER发牌员/STAFF店员(预留)',
  `status`        tinyint     NOT NULL DEFAULT 0 COMMENT '状态 0启用 1停用(停用即校验失效)',
  `creator`       varchar(64) NULL DEFAULT '',
  `create_time`   datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`       varchar(64) NULL DEFAULT '',
  `update_time`   datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`       bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_shop_user` (`shop_id`, `user_id`, `role_type`),
  KEY `idx_shop_admin` (`shop_id`, `admin_user_id`, `status`)
) ENGINE = InnoDB COMMENT '门店员工绑定(会员↔员工账号，替代配置文件)';

CREATE TABLE IF NOT EXISTS `bar_dealer_duty` (
  `id`            bigint   NOT NULL AUTO_INCREMENT COMMENT '在岗记录编号',
  `shop_id`       bigint   NOT NULL COMMENT '门店编号',
  `table_id`      bigint   NOT NULL COMMENT '桌号(bar_table.id)',
  `user_id`       bigint   NOT NULL COMMENT '在岗发牌员会员编号',
  `admin_user_id` bigint   NOT NULL COMMENT '在岗发牌员员工账号编号(操作留痕链)',
  `status`        tinyint  NOT NULL DEFAULT 0 COMMENT '状态 0在岗 1离岗',
  `claim_time`    datetime NOT NULL COMMENT '上岗(扫码确认)时间',
  `release_time`  datetime NULL DEFAULT NULL COMMENT '离岗时间',
  `creator`       varchar(64)  NULL DEFAULT '',
  `create_time`   datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`       varchar(64)  NULL DEFAULT '',
  `update_time`   datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`       bit(1)   NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_table_status` (`table_id`, `status`),
  KEY `idx_shop_user` (`shop_id`, `user_id`, `id`)
) ENGINE = InnoDB COMMENT '荷官在岗记录(同桌同时仅一名在岗=应用层校验，见索引注释)';

CREATE TABLE IF NOT EXISTS `bar_round_player` (
  `id`                 bigint      NOT NULL AUTO_INCREMENT COMMENT '记录编号',
  `tournament_id`      bigint      NOT NULL COMMENT '对局编号(bar_tournament.id)',
  `shop_id`            bigint      NOT NULL COMMENT '门店编号',
  `user_id`            bigint      NOT NULL COMMENT '玩家会员编号(荷官本人占座参玩亦记一条)',
  `seat_no`            int         NOT NULL COMMENT '座位号 1-9',
  `seat_table_id`      bigint      NOT NULL COMMENT '座位所在桌号(冗余，便于按桌查)',
  `join_type`          varchar(20) NOT NULL COMMENT '加入方式 SEAT开局占座/REVIVAL中途买复活套餐加入',
  `status`             tinyint     NOT NULL DEFAULT 0 COMMENT '状态 0在场 1下位 2结算离场',
  `join_time`          datetime    NOT NULL COMMENT '入局时间(开局快照或中途加入)',
  `elim_time`          datetime    NULL DEFAULT NULL COMMENT '下位/离场时间',
  `buy_ticket_flow_id` bigint      NULL DEFAULT NULL COMMENT '中途加入核销复活套餐的资产流水(bar_asset_flow.id)；开局占座为NULL',
  `creator`            varchar(64) NULL DEFAULT '',
  `create_time`        datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`            varchar(64) NULL DEFAULT '',
  `update_time`        datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`            bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_round_user` (`tournament_id`, `user_id`),
  KEY `idx_shop_user` (`shop_id`, `user_id`, `id`),
  KEY `idx_table_status` (`seat_table_id`, `status`)
) ENGINE = InnoDB COMMENT '局-玩家关联(买位/入座/下位明细)';

CREATE TABLE IF NOT EXISTS `bar_reward_rule` (
  `id`            bigint      NOT NULL AUTO_INCREMENT COMMENT '规则编号',
  `shop_id`       bigint      NOT NULL COMMENT '门店编号',
  `season_id`     bigint      NOT NULL DEFAULT 0 COMMENT '赛季编号，0=门店默认(对齐bar_score_rule覆盖习惯)',
  `format_code`   varchar(50) NOT NULL COMMENT '赛制编码(与bar_score_rule.format_code同域)',
  `rank`          tinyint     NOT NULL COMMENT '名次 1/2/3',
  `asset_type`    varchar(20) NOT NULL COMMENT '奖励资产类型(BarAssetType枚举值 BALANCE/DRINK_CARD/TICKET/CHIP/FRAGMENT)',
  `asset_item_id` bigint      NOT NULL DEFAULT 0 COMMENT '券种编号；TICKET券种必填，其余固定0',
  `asset_amount`  bigint      NOT NULL DEFAULT 0 COMMENT '发放数量(见文件头单位约定)',
  `status`        tinyint     NOT NULL DEFAULT 0 COMMENT '状态 0启用 1停用',
  `creator`       varchar(64) NULL DEFAULT '',
  `create_time`   datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`       varchar(64) NULL DEFAULT '',
  `update_time`   datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`       bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_reward` (`shop_id`, `season_id`, `format_code`, `rank`, `asset_type`, `asset_item_id`),
  KEY `idx_shop_format` (`shop_id`, `format_code`, `rank`)
) ENGINE = InnoDB COMMENT '按名次奖励规则(同赛制每名次可配多资产=多行)';

-- ------------------------------------------------ bar_tournament 增列/增索引（判空后 ADD，幂等）
DELIMITER $$
DROP PROCEDURE IF EXISTS upgrade_dealer_flow_20261101$$
CREATE PROCEDURE upgrade_dealer_flow_20261101()
BEGIN
    DECLARE col_count INT DEFAULT 0;
    DECLARE idx_count INT DEFAULT 0;

    -- table_id：本局所在桌号；NULL=历史无桌局
    SELECT COUNT(*) INTO col_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'bar_tournament'
       AND column_name = 'table_id';
    IF col_count = 0 THEN
        ALTER TABLE `bar_tournament`
            ADD COLUMN `table_id` BIGINT NULL
            COMMENT '本局所在桌号；NULL=历史无桌局/未绑桌(一桌一局约束由应用层校验)';
    END IF;

    -- dealer_duty_id：开局时在岗荷官记录
    SELECT COUNT(*) INTO col_count
      FROM information_schema.columns
     WHERE table_schema = DATABASE()
       AND table_name = 'bar_tournament'
       AND column_name = 'dealer_duty_id';
    IF col_count = 0 THEN
        ALTER TABLE `bar_tournament`
            ADD COLUMN `dealer_duty_id` BIGINT NULL
            COMMENT '开局时在岗荷官记录(bar_dealer_duty.id)；NULL=历史无荷官链路';
    END IF;

    -- idx_shop_table_status：支撑「一桌仅一局进行中」快速检查
    SELECT COUNT(*) INTO idx_count
      FROM information_schema.statistics
     WHERE table_schema = DATABASE()
       AND table_name = 'bar_tournament'
       AND index_name = 'idx_shop_table_status';
    IF idx_count = 0 THEN
        ALTER TABLE `bar_tournament`
            ADD INDEX `idx_shop_table_status` (`shop_id`, `table_id`, `status`);
    END IF;
END$$
CALL upgrade_dealer_flow_20261101()$$
DROP PROCEDURE IF EXISTS upgrade_dealer_flow_20261101$$
DELIMITER ;

-- ------------------------------------------------ 菜单根 6000（不存在则补建，已存在则不动）
INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT 6000, '酒馆管理', '', 1, 90, 0, 'bar', 'beer', '', NULL, 0, b'1', b'1', b'1', 'dealer-flow-20261101', NOW(), 'dealer-flow-20261101', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` = 6000);

-- ------------------------------------------------ 菜单权限点 6023-6025（占用紧接 6010-6022；6100+ 为页面节点段勿混用）
INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT * FROM (
    SELECT 6023 AS `id`, '发牌员工作台' AS `name`, 'bar:dealer:operate' AS `permission`, 3 AS `type`, 14 AS `sort`,
           6000 AS `parent_id`, '' AS `path`, '' AS `icon`, '' AS `component`, NULL AS `component_name`,
           0 AS `status`, b'1' AS `visible`, b'1' AS `keep_alive`, b'1' AS `always_show`,
           'dealer-flow-20261101' AS `creator`, NOW() AS `create_time`, 'dealer-flow-20261101' AS `updater`, NOW() AS `update_time`, b'0' AS `deleted`
    UNION ALL
    SELECT 6024, '赛制与奖励管理', 'bar:format:write', 3, 15, 6000, '', '', '', NULL,
           0, b'1', b'1', b'1', 'dealer-flow-20261101', NOW(), 'dealer-flow-20261101', NOW(), b'0'
    UNION ALL
    SELECT 6025, '发牌员绑定管理', 'bar:staffbind:write', 3, 16, 6000, '', '', '', NULL,
           0, b'1', b'1', b'1', 'dealer-flow-20261101', NOW(), 'dealer-flow-20261101', NOW(), b'0'
) new_menu
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id` IN (6023, 6024, 6025));

-- ------------------------------------------------ 角色绑定：6001(bar_staff) 与 super_admin，幂等
-- 6001 为预留酒馆角色（bar_staff，见 docs/ADMIN_FEATURE_COVERAGE_20261017.md）；
-- super_admin 平台本有全权限，此绑定仅为菜单树显式可见，按需求补充。
-- 角色 6001 在目标库不存在时对应行静默跳过（JOIN 不命中），属预期幂等行为。
INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT r.`id`, m.`id`, 'dealer-flow-20261101', NOW(), 'dealer-flow-20261101', NOW(), b'0', r.`tenant_id`
FROM `system_role` r
JOIN `system_menu` m ON m.`id` IN (6000, 6023, 6024, 6025) AND m.`deleted` = b'0'
WHERE r.`deleted` = b'0'
  AND (r.`id` = 6001 OR r.`code` = 'super_admin')
  AND NOT EXISTS (
      SELECT 1 FROM `system_role_menu` x
       WHERE x.`role_id` = r.`id`
         AND x.`menu_id` = m.`id`
         AND x.`tenant_id` = r.`tenant_id`
         AND x.`deleted` = b'0'
  );
