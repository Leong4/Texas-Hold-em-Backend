CREATE TABLE IF NOT EXISTS `bar_shop` (
  `id`           bigint      NOT NULL COMMENT '门店编号(bar域内自持)',
  `name`         varchar(64) NOT NULL COMMENT '门店名称',
  `status`       tinyint     NOT NULL DEFAULT 0 COMMENT '状态 0营业 1停业',
  `mall_shop_id` bigint      NULL COMMENT '结算映射：商城域yshop_store_shop主键；NULL=未配置，菜单与下单交接阻断',
  PRIMARY KEY (`id`)
) ENGINE = InnoDB COMMENT '酒馆门店';

CREATE TABLE IF NOT EXISTS `bar_ticket_item` (
  `id`          bigint       NOT NULL AUTO_INCREMENT COMMENT '券种编号',
  `shop_id`     bigint       NOT NULL COMMENT '门店编号',
  `name`        varchar(64)  NOT NULL COMMENT '券种名称，如 88元铂金酒水券',
  `denom_fen`   int          NOT NULL DEFAULT 0 COMMENT '面额(分)',
  `status`      tinyint      NOT NULL DEFAULT 0 COMMENT '状态 0启用 1停用',
  `creator`     varchar(64)  NULL DEFAULT '',
  `create_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`     varchar(64)  NULL DEFAULT '',
  `update_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     bit(1)       NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_shop` (`shop_id`)
) ENGINE = InnoDB COMMENT '酒水券种定义';

CREATE TABLE IF NOT EXISTS `bar_member_asset` (
  `id`          bigint      NOT NULL AUTO_INCREMENT COMMENT '账户编号',
  `shop_id`     bigint      NOT NULL COMMENT '门店编号',
  `user_id`     bigint      NOT NULL COMMENT '会员编号(yshop_user.id)',
  `asset_type`  varchar(20) NOT NULL COMMENT '资产类型 BALANCE/DRINK_CARD/TICKET/CHIP/FRAGMENT',
  `item_id`     bigint      NOT NULL DEFAULT 0 COMMENT '券种编号；非券种固定0',
  `qty`         bigint      NOT NULL DEFAULT 0 COMMENT '数量(见文件头单位约定)',
  `creator`     varchar(64) NULL DEFAULT '',
  `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`     varchar(64) NULL DEFAULT '',
  `update_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_asset` (`shop_id`, `user_id`, `asset_type`, `item_id`),
  KEY `idx_rank` (`shop_id`, `asset_type`, `qty`)
) ENGINE = InnoDB COMMENT '会员资产账户';

CREATE TABLE IF NOT EXISTS `bar_asset_flow` (
  `id`          bigint      NOT NULL AUTO_INCREMENT COMMENT '流水编号',
  `shop_id`     bigint      NOT NULL COMMENT '门店编号',
  `user_id`     bigint      NOT NULL COMMENT '会员编号',
  `asset_type`  varchar(20) NOT NULL COMMENT '资产类型',
  `item_id`     bigint      NOT NULL DEFAULT 0 COMMENT '券种编号；非券种固定0',
  `delta`       bigint      NOT NULL COMMENT '变动量(正得负耗)',
  `after_qty`   bigint      NOT NULL COMMENT '变动后余额',
  `request_id`  varchar(64) NULL DEFAULT NULL COMMENT '外部请求防重键',
  `biz_type`    varchar(20) NOT NULL COMMENT '来源 RECHARGE/ORDER/GRANT/CONSUME/SETTLE/ADJUST/SCAN',
  `biz_id`      bigint      NULL DEFAULT NULL COMMENT '来源单据编号',
  `remark`      varchar(200) NULL DEFAULT '',
  `creator`     varchar(64) NULL DEFAULT '',
  `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`     varchar(64) NULL DEFAULT '',
  `update_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_asset_request` (`shop_id`, `user_id`, `request_id`),
  KEY `idx_user_item` (`shop_id`, `user_id`, `asset_type`, `item_id`, `id`)
) ENGINE = InnoDB COMMENT '资产流水';

CREATE TABLE IF NOT EXISTS `bar_stored_wine` (
  `id`           bigint       NOT NULL AUTO_INCREMENT COMMENT '寄存单编号',
  `shop_id`      bigint       NOT NULL COMMENT '门店编号',
  `user_id`      bigint       NOT NULL COMMENT '会员编号',
  `product_name` varchar(100) NOT NULL COMMENT '酒品名称',
  `quantity`     int          NOT NULL DEFAULT 0 COMMENT '瓶数',
  `status`       tinyint      NOT NULL DEFAULT 0 COMMENT '状态 0在存 1已取',
  `in_time`      datetime     NOT NULL COMMENT '寄存时间',
  `out_time`     datetime     NULL DEFAULT NULL COMMENT '取酒时间',
  `remark`       varchar(200) NULL DEFAULT '',
  `creator`      varchar(64)  NULL DEFAULT '',
  `create_time`  datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`      varchar(64)  NULL DEFAULT '',
  `update_time`  datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`      bit(1)       NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_user` (`shop_id`, `user_id`, `status`)
) ENGINE = InnoDB COMMENT '存酒寄存';

CREATE TABLE IF NOT EXISTS `bar_season` (
  `id`            bigint      NOT NULL AUTO_INCREMENT COMMENT '赛季编号',
  `shop_id`       bigint      NOT NULL COMMENT '门店编号',
  `name`          varchar(64) NOT NULL COMMENT '赛季名称，如 上水春季赛',
  `start_time`    datetime    NOT NULL COMMENT '开始时间',
  `end_time`      datetime    NOT NULL COMMENT '结束时间',
  `inherit_ratio` int         NOT NULL DEFAULT 0 COMMENT '新赛季继承上赛季分比例(%)',
  `inherit_cap`   int         NOT NULL DEFAULT 0 COMMENT '继承分段位分上限，0=不限制',
  `status`        tinyint     NOT NULL DEFAULT 0 COMMENT '状态 0进行中 1已结束',
  `creator`       varchar(64) NULL DEFAULT '',
  `create_time`   datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`       varchar(64) NULL DEFAULT '',
  `update_time`   datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`       bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_shop` (`shop_id`, `status`, `start_time`)
) ENGINE = InnoDB COMMENT '段位赛季';

CREATE TABLE IF NOT EXISTS `bar_tier_config` (
  `id`          bigint       NOT NULL AUTO_INCREMENT COMMENT '天梯档编号',
  `season_id`   bigint       NOT NULL COMMENT '赛季编号',
  `threshold`   int          NOT NULL COMMENT '段位分门槛',
  `name`        varchar(50)  NOT NULL COMMENT '段位名，如 英勇黄铜IV',
  `gift_desc`   varchar(200) NULL DEFAULT '' COMMENT '礼包描述(展示用)',
  `gift_json`   varchar(500) NULL DEFAULT '' COMMENT '礼包发放清单JSON，如 {"DRINK_CARD":30,"CHIP":2000}',
  `creator`     varchar(64)  NULL DEFAULT '',
  `create_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`     varchar(64)  NULL DEFAULT '',
  `update_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     bit(1)       NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_season` (`season_id`, `threshold`)
) ENGINE = InnoDB COMMENT '段位天梯配置';

CREATE TABLE IF NOT EXISTS `bar_rank_score` (
  `id`          bigint      NOT NULL AUTO_INCREMENT COMMENT '编号',
  `shop_id`     bigint      NOT NULL COMMENT '门店编号',
  `user_id`     bigint      NOT NULL COMMENT '会员编号',
  `season_id`   bigint      NOT NULL COMMENT '赛季编号',
  `score`       int         NOT NULL DEFAULT 0 COMMENT '当前段位分',
  `tier_name`   varchar(50) NULL DEFAULT NULL COMMENT '已达最高段位名(礼包防重发)',
  `tier_threshold` int      NOT NULL DEFAULT 0 COMMENT '已达最高段位门槛(礼包防重发)',
  `score_reached_time` datetime NULL COMMENT '当前积分到达时间;旧记录未知时为空',
  `creator`     varchar(64) NULL DEFAULT '',
  `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`     varchar(64) NULL DEFAULT '',
  `update_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_season` (`shop_id`, `user_id`, `season_id`)
) ENGINE = InnoDB COMMENT '会员段位分';

CREATE TABLE IF NOT EXISTS `bar_score_flow` (
  `id`          bigint       NOT NULL AUTO_INCREMENT COMMENT '流水编号',
  `shop_id`     bigint       NOT NULL COMMENT '门店编号',
  `user_id`     bigint       NOT NULL COMMENT '会员编号',
  `season_id`   bigint       NOT NULL COMMENT '赛季编号',
  `delta`       int          NOT NULL COMMENT '分值变动',
  `after_score` int          NOT NULL COMMENT '变动后分值',
  `requested_delta` int      NULL COMMENT '钳制前请求分值;delta为实际变动',
  `biz_type`    varchar(20)  NOT NULL COMMENT 'SETTLE/TASK/PENALTY/INHERIT/GIFT/ADJUST',
  `biz_id`      bigint       NULL DEFAULT NULL COMMENT '关联赛事编号',
  `reason`      varchar(200) NULL DEFAULT '',
  `biz_date`    date         NOT NULL COMMENT '归属营业日(按开局时间12点切日)',
  `creator`     varchar(64)  NULL DEFAULT '',
  `create_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`     varchar(64)  NULL DEFAULT '',
  `update_time` datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     bit(1)       NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_score_business` (`shop_id`, `user_id`, `season_id`, `biz_type`, `biz_id`),
  KEY `idx_rank_window` (`shop_id`, `season_id`, `biz_date`, `user_id`),
  KEY `idx_user` (`shop_id`, `user_id`, `season_id`, `id`)
) ENGINE = InnoDB COMMENT '段位分流水';

CREATE TABLE IF NOT EXISTS `bar_member_day_stat` (
  `id`               bigint      NOT NULL AUTO_INCREMENT COMMENT '编号',
  `shop_id`          bigint      NOT NULL COMMENT '门店编号',
  `user_id`          bigint      NOT NULL COMMENT '会员编号',
  `biz_date`         date        NOT NULL COMMENT '营业日(12点切日)',
  `played_count`     int         NOT NULL DEFAULT 0 COMMENT '有效完赛场次',
  `top3_count`       int         NOT NULL DEFAULT 0 COMMENT '进前三场次',
  `first_win`        tinyint     NOT NULL DEFAULT 0 COMMENT '是否已获每日首胜',
  `first_win_format` varchar(50) NULL DEFAULT '' COMMENT '首胜赛制',
  `creator`          varchar(64) NULL DEFAULT '',
  `create_time`      datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`          varchar(64) NULL DEFAULT '',
  `update_time`      datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`          bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_day` (`shop_id`, `user_id`, `biz_date`)
) ENGINE = InnoDB COMMENT '会员营业日统计';

CREATE TABLE IF NOT EXISTS `bar_score_rule` (
  `id`              bigint      NOT NULL AUTO_INCREMENT COMMENT '规则编号',
  `shop_id`         bigint      NOT NULL COMMENT '门店编号',
  `season_id`       bigint      NOT NULL DEFAULT 0 COMMENT '赛季编号，0=门店默认',
  `format_code`     varchar(50) NOT NULL COMMENT '赛制编码，如 PLATINUM',
  `format_name`     varchar(50) NOT NULL COMMENT '赛制名称，如 铂金赛',
  `seat_point`      int         NOT NULL DEFAULT 0 COMMENT '上桌分',
  `rebuy_point`     int         NOT NULL DEFAULT 0 COMMENT 'Rebuy分',
  `first_point`     int         NOT NULL DEFAULT 0 COMMENT '第1名分',
  `second_point`    int         NOT NULL DEFAULT 0 COMMENT '第2名分',
  `third_point`     int         NOT NULL DEFAULT 0 COMMENT '第3名分',
  `first_win_point` int         NOT NULL DEFAULT 0 COMMENT '每日首胜分',
  `score_day`       varchar(24) NULL COMMENT '计分日：SUN..SAT 或 DATE:yyyy-MM-dd',
  `score_time`      varchar(5)  NULL COMMENT '计分时间 HH:mm',
  `status`          tinyint     NOT NULL DEFAULT 0 COMMENT '状态 0启用 1停用',
  `creator`         varchar(64) NULL DEFAULT '',
  `create_time`     datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`         varchar(64) NULL DEFAULT '',
  `update_time`     datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`         bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rule` (`shop_id`, `season_id`, `format_code`)
) ENGINE = InnoDB COMMENT '赛制计分规则';

CREATE TABLE IF NOT EXISTS `bar_tournament` (
  `id`            bigint       NOT NULL AUTO_INCREMENT COMMENT '赛事编号',
  `shop_id`       bigint       NOT NULL COMMENT '门店编号',
  `season_id`     bigint       NOT NULL DEFAULT 0 COMMENT '赛季编号',
  `format_code`   varchar(50)  NOT NULL COMMENT '赛制编码',
  `name`          varchar(100) NOT NULL COMMENT '赛事名称',
  `start_time`    datetime     NOT NULL COMMENT '开局时间(计分归属依据)',
  `status`        tinyint      NOT NULL DEFAULT 0 COMMENT '状态 0待开赛 1进行中 2已结算 3作废',
  `table_id`      bigint       NULL COMMENT '本局所在桌号；NULL=历史无桌局/未绑桌(一桌一局约束由应用层校验)',
  `dealer_duty_id` bigint      NULL COMMENT '开局时在岗工作人员记录(bar_dealer_duty.id)；NULL=历史无工作人员链路',
  `rule_snapshot` varchar(1500) NULL DEFAULT '' COMMENT '开局时计分规则快照JSON',
  `result_json`   text NULL COMMENT '结算结果JSON',
  `creator`       varchar(64)  NULL DEFAULT '',
  `create_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`       varchar(64)  NULL DEFAULT '',
  `update_time`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`       bit(1)       NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_shop` (`shop_id`, `status`, `start_time`),
  KEY `idx_shop_table_status` (`shop_id`, `table_id`, `status`)
) ENGINE = InnoDB COMMENT '赛事';

CREATE TABLE IF NOT EXISTS `bar_table` (
  `id`          bigint      NOT NULL AUTO_INCREMENT COMMENT '桌号',
  `shop_id`     bigint      NOT NULL COMMENT '门店编号',
  `table_code`  varchar(20) NOT NULL COMMENT '桌编码，如 T1',
  `name`        varchar(50) NOT NULL COMMENT '桌名，如 一号桌',
  `status`      tinyint     NOT NULL DEFAULT 0 COMMENT '状态 0空闲 1使用中',
  `creator`     varchar(64) NULL DEFAULT '',
  `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`     varchar(64) NULL DEFAULT '',
  `update_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     bit(1)      NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_shop_table` (`shop_id`, `table_code`)
) ENGINE = InnoDB COMMENT '桌台';

CREATE TABLE IF NOT EXISTS `bar_seat` (
  `id`          bigint   NOT NULL AUTO_INCREMENT COMMENT '座位编号',
  `shop_id`     bigint   NOT NULL COMMENT '门店编号',
  `table_id`    bigint   NOT NULL COMMENT '桌号',
  `seat_no`     int      NOT NULL COMMENT '座位号 1-9，0=DEALER',
  `user_id`     bigint   NULL DEFAULT NULL COMMENT '就座会员编号',
  `status`      tinyint  NOT NULL DEFAULT 0 COMMENT '状态 0空座 1占用',
  `seat_time`   datetime NULL DEFAULT NULL COMMENT '就座时间',
  `creator`     varchar(64)  NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater`     varchar(64)  NULL DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`     bit(1)   NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_table_seat` (`table_id`, `seat_no`),
  KEY `idx_shop_user` (`shop_id`, `user_id`, `status`)
) ENGINE = InnoDB COMMENT '座位';

CREATE TABLE IF NOT EXISTS bar_day_close (
 shop_id bigint NOT NULL,
 season_id bigint NOT NULL,
 biz_date date NOT NULL,
 closed_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(shop_id,biz_date)
);
CREATE TABLE IF NOT EXISTS bar_sku_grant (
 id bigint NOT NULL AUTO_INCREMENT PRIMARY KEY,
 shop_id bigint NOT NULL, product_id bigint NOT NULL, asset_type varchar(20) NOT NULL,
 item_id bigint NOT NULL DEFAULT 0, qty bigint NOT NULL,
 creator varchar(64), updater varchar(64), create_time datetime DEFAULT CURRENT_TIMESTAMP,
 update_time datetime DEFAULT CURRENT_TIMESTAMP, deleted bit DEFAULT 0 NOT NULL,
 UNIQUE(shop_id,product_id,asset_type,item_id)
);
CREATE TABLE IF NOT EXISTS bar_order_grant (
 order_id varchar(32) PRIMARY KEY, shop_id bigint NOT NULL,user_id bigint NOT NULL,
 plan_json longtext, auto_allowed bit NOT NULL DEFAULT 1, status varchar(20) NOT NULL,last_error varchar(200),
 create_time datetime DEFAULT CURRENT_TIMESTAMP,update_time datetime DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS yshop_store_order (
 id bigint PRIMARY KEY, order_id varchar(32) NOT NULL, uid bigint NOT NULL,shop_id bigint,
 pay_asset varchar(16) NOT NULL DEFAULT 'CASH',drink_card_tenths_payable bigint,drink_card_shop_id bigint,
 paid int DEFAULT 0,refund_status int DEFAULT 0,status int DEFAULT 0,
 deleted bit DEFAULT 0,is_system_del int DEFAULT 0
);
CREATE TABLE IF NOT EXISTS yshop_store_order_cart_info (
 id bigint PRIMARY KEY,order_id varchar(32),product_id bigint,number int
);
CREATE TABLE IF NOT EXISTS yshop_store_product (
 id bigint PRIMARY KEY,shop_id bigint,deleted bit DEFAULT 0
);
CREATE TABLE IF NOT EXISTS infra_config (
 id bigint AUTO_INCREMENT PRIMARY KEY,category varchar(50),type int,name varchar(100),
 config_key varchar(100) UNIQUE,value varchar(500),visible bit,creator varchar(64),
 updater varchar(64),create_time datetime DEFAULT CURRENT_TIMESTAMP,
 update_time datetime DEFAULT CURRENT_TIMESTAMP,deleted bit DEFAULT 0
);

-- [patrol3] V3退款预留表：与bar_full_test.sql(H2版)对齐，修复clean脚本引用缺表导致的级联失败
CREATE TABLE IF NOT EXISTS bar_order_refund_reservation (
 order_id varchar(32) PRIMARY KEY, out_refund_no varchar(32) NOT NULL,
 status varchar(32) NOT NULL, original_grant_status varchar(32),
 plan_json text, assets_reserved bit DEFAULT 0, last_error varchar(255),
 update_time datetime(3) DEFAULT CURRENT_TIMESTAMP(3)
);

-- 工作台域四表（与 sql/bar-schema.sql 同构，2026-11-01）
CREATE TABLE IF NOT EXISTS `bar_staff_binding` (
  `id`            bigint      NOT NULL AUTO_INCREMENT COMMENT '绑定编号',
  `shop_id`       bigint      NOT NULL COMMENT '门店编号',
  `user_id`       bigint      NOT NULL COMMENT '会员编号(yshop_user.id，小程序登录主体)',
  `admin_user_id` bigint      NOT NULL COMMENT '员工账号编号(system_users.id，RBAC权限载体)',
  `role_type`     varchar(20) NOT NULL COMMENT '角色 DEALER工作人员/STAFF店员(预留)',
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
  `user_id`       bigint   NOT NULL COMMENT '在岗工作人员会员编号',
  `admin_user_id` bigint   NOT NULL COMMENT '在岗工作人员员工账号编号(操作留痕链)',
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
) ENGINE = InnoDB COMMENT '工作人员在岗记录(同桌同时仅一名在岗=应用层校验，见索引注释)';

CREATE TABLE IF NOT EXISTS `bar_tournament_event` (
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
) ENGINE=InnoDB COMMENT='赛事工作人员交接与结算审批追加事件';

CREATE TABLE IF NOT EXISTS `bar_round_player` (
  `id`                 bigint      NOT NULL AUTO_INCREMENT COMMENT '记录编号',
  `tournament_id`      bigint      NOT NULL COMMENT '对局编号(bar_tournament.id)',
  `shop_id`            bigint      NOT NULL COMMENT '门店编号',
  `user_id`            bigint      NOT NULL COMMENT '玩家会员编号(工作人员本人占座参玩亦记一条)',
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
