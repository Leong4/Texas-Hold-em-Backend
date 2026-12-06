-- 盲注时钟云同步（升盲 GOAL P1）—— 5 表 + 菜单权限
-- 口径：一场 = 一次 open → close，落一条 bar_clock_session；elapsedSec 暂停不计；台号只由服务端下发。

-- 1) 盲注模板
CREATE TABLE IF NOT EXISTS bar_clock_template (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  shop_id BIGINT NOT NULL COMMENT '门店编号',
  code VARCHAR(32) NOT NULL COMMENT '模板编码（店内唯一）',
  name VARCHAR(64) NOT NULL COMMENT '模板名称',
  auto_advance TINYINT NOT NULL DEFAULT 1 COMMENT '自动升盲 0关 1开',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0草稿 1启用 2停用',
  version INT NOT NULL DEFAULT 1 COMMENT '版本：编辑即+1，开赛快照用',
  remark VARCHAR(255) NULL,
  creator VARCHAR(64) DEFAULT '',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  updater VARCHAR(64) DEFAULT '',
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted BIT(1) NOT NULL DEFAULT b'0',
  UNIQUE KEY uk_clock_tpl (shop_id, code, deleted),
  KEY idx_clock_tpl_shop (shop_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '盲注模板';

-- 2) 模板级别
CREATE TABLE IF NOT EXISTS bar_clock_template_level (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  template_id BIGINT NOT NULL,
  level_no INT NOT NULL COMMENT '级别号，从 1',
  small_blind INT NOT NULL DEFAULT 0,
  big_blind INT NOT NULL DEFAULT 0,
  ante INT NOT NULL DEFAULT 0,
  duration_sec INT NOT NULL COMMENT '60-3599',
  is_break TINYINT NOT NULL DEFAULT 0,
  note VARCHAR(64) NULL,
  UNIQUE KEY uk_clock_level (template_id, level_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '盲注模板级别';

-- 3) 电视设备（token 只存 sha256）
CREATE TABLE IF NOT EXISTS bar_clock_device (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  shop_id BIGINT NOT NULL,
  device_no VARCHAR(64) NOT NULL,
  name VARCHAR(64) NULL,
  table_id BIGINT NULL,
  table_code VARCHAR(32) NULL,
  table_name VARCHAR(64) NULL,
  token_hash VARCHAR(128) NULL,
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0待配对 1已绑定 2停用',
  app_version VARCHAR(16) NULL,
  last_seen_at DATETIME NULL,
  last_ip VARCHAR(64) NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_clock_device_no (device_no),
  KEY idx_clock_device_shop (shop_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '盲注时钟电视设备（同台号仅一台 status=1，应用层保证）';

-- 4) 时钟场次（开赛快照，进行中不受模板热更影响）
CREATE TABLE IF NOT EXISTS bar_clock_session (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  shop_id BIGINT NOT NULL,
  device_id BIGINT NOT NULL,
  table_id BIGINT NULL,
  table_code VARCHAR(32) NULL,
  table_name VARCHAR(64) NULL,
  template_id BIGINT NOT NULL,
  template_code VARCHAR(32) NOT NULL,
  template_version INT NOT NULL,
  template_snapshot JSON NULL,
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1进行中 2已暂停 3已结束',
  level_index INT NOT NULL DEFAULT 0,
  level_remaining_sec INT NOT NULL DEFAULT 0,
  elapsed_sec INT NOT NULL DEFAULT 0,
  started_at DATETIME(3) NOT NULL,
  level_started_at DATETIME(3) NULL,
  ended_at DATETIME(3) NULL,
  last_report_at DATETIME(3) NULL,
  seq BIGINT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_clock_session_live (shop_id, status, started_at),
  KEY idx_clock_session_device (device_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '盲注时钟场次';

-- 5) 配对码用 Redis（clock:pair:{code} TTL 600s），无表。

-- ============ 菜单与权限（parent=6000 酒馆管理，id 从 6185 起，写法照 rank-period-menu-20261118.sql）============
INSERT INTO system_menu (id, name, permission, type, sort, parent_id, path, icon, component, component_name,
                         status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
VALUES (6185, '盲注时钟', '', 2, 12, 6000, 'clock', 'ep:alarm-clock', 'bar/clock/index', 'BarClock',
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0')
ON DUPLICATE KEY UPDATE name = VALUES(name);

INSERT INTO system_menu (id, name, permission, type, sort, parent_id, path, icon, component, component_name,
                         status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
VALUES (6186, '盲注模板查询', 'bar:clock:template:query', 3, 1, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6187, '盲注模板新增', 'bar:clock:template:create', 3, 2, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6188, '盲注模板修改', 'bar:clock:template:update', 3, 3, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6189, '盲注模板删除', 'bar:clock:template:delete', 3, 4, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6190, '时钟设备配对', 'bar:clock:device:create', 3, 5, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6191, '时钟设备查询', 'bar:clock:device:query', 3, 6, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6192, '时钟设备管理', 'bar:clock:device:update', 3, 7, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6193, '时钟设备解绑', 'bar:clock:device:delete', 3, 8, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6194, '时钟场次查询', 'bar:clock:session:query', 3, 9, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
       (6195, '时钟场次停止', 'bar:clock:session:update', 3, 10, 6185, '', '', '', NULL,
        0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0')
ON DUPLICATE KEY UPDATE name = VALUES(name);

-- 角色授权（照 rank-period-menu 写法：有酒馆管理页权限的角色全授予，幂等）
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT DISTINCT rm.role_id, m.id, '1', NOW(), '1', NOW(), b'0', rm.tenant_id
FROM system_menu target
JOIN system_menu parent ON parent.id = 6000 AND parent.deleted = b'0'
JOIN system_menu m ON m.parent_id = 6185 AND m.deleted = b'0'
JOIN system_role_menu rm ON rm.menu_id = parent.id AND rm.deleted = b'0'
WHERE NOT EXISTS (SELECT 1 FROM system_role_menu x WHERE x.role_id = rm.role_id AND x.menu_id = m.id AND x.deleted = b'0');

-- ============ 回滚段 ============
-- ROLLBACK:
-- DELETE FROM system_role_menu WHERE menu_id BETWEEN 6185 AND 6195;
-- DELETE FROM system_menu WHERE id BETWEEN 6185 AND 6195;
-- DROP TABLE IF EXISTS bar_clock_session;
-- DROP TABLE IF EXISTS bar_clock_device;
-- DROP TABLE IF EXISTS bar_clock_template_level;
-- DROP TABLE IF EXISTS bar_clock_template;
