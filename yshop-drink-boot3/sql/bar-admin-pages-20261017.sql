-- 上水RIVER酒馆管理页面导航（2026-10-17）
-- 仅新增已落盘组件的页面节点，并复用角色已有的 bar:* read 权限映射页面导航。
-- 不添加权限点、不修改 6010-6022 或其 role_menu、不授予 role_id=2/common/super_admin。
-- 前置：先核对 6000-6022 已按 bar-menu-20261013.sql 建立；本脚本不创建或迁移 bar_shop。
-- 碰撞：目标 ID 不存在时插入；已存在时必须与本脚本的目标行完全匹配，否则 SIGNAL 并回滚。
-- 事务：过程内执行全部变更，任一 SQL 错误由 handler ROLLBACK 后重新抛出；CALL 成功后删除临时过程。
-- 执行前应备份 system_menu/system_role_menu，并使用 MySQL 客户端执行本文件。

DROP PROCEDURE IF EXISTS `bar_admin_pages_20261017_apply`;
DELIMITER $$
CREATE PROCEDURE `bar_admin_pages_20261017_apply`()
SQL SECURITY INVOKER
BEGIN
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    START TRANSACTION;

    IF NOT EXISTS (
        SELECT 1 FROM `system_menu`
        WHERE `id`=6000 AND `name`='酒馆管理' AND `permission`=''
          AND `parent_id`=0 AND `path`='bar' AND COALESCE(`component`,'')='' AND `type` IN (1,2) AND `deleted`=b'0'
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='bar menu root 6000 missing or conflicting';
    END IF;

    IF EXISTS (
        SELECT 1 FROM `system_menu`
        WHERE `parent_id`=0 AND `path`='bar' AND `deleted`=b'0' AND `id`<>6000
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='bar menu root path collision';
    END IF;

    IF (SELECT COUNT(*) FROM `system_menu` WHERE `id` BETWEEN 6010 AND 6022) <> 13
       OR EXISTS (
           SELECT 1 FROM `system_menu` m
           WHERE m.`id` BETWEEN 6010 AND 6022
             AND (m.`parent_id`<>6000 OR m.`type`<>3 OR m.`deleted`<>b'0'
               OR NOT (
                   (m.`id`=6010 AND m.`permission`='bar:season:read') OR
                   (m.`id`=6011 AND m.`permission`='bar:season:write') OR
                   (m.`id`=6012 AND m.`permission`='bar:rule:read') OR
                   (m.`id`=6013 AND m.`permission`='bar:rule:write') OR
                   (m.`id`=6014 AND m.`permission`='bar:tournament:read') OR
                   (m.`id`=6015 AND m.`permission`='bar:tournament:write') OR
                   (m.`id`=6016 AND m.`permission`='bar:score:read') OR
                   (m.`id`=6017 AND m.`permission`='bar:score:write') OR
                   (m.`id`=6018 AND m.`permission`='bar:asset:read') OR
                   (m.`id`=6019 AND m.`permission`='bar:asset:write') OR
                   (m.`id`=6020 AND m.`permission`='bar:wine:read') OR
                   (m.`id`=6021 AND m.`permission`='bar:wine:write') OR
                   (m.`id`=6022 AND m.`permission`='bar:table:write')
               ))
       ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='bar permission menu IDs 6010-6022 missing or conflicting';
    END IF;

    IF EXISTS (
        SELECT 1 FROM `system_menu` m
        WHERE m.`id` IN (6100,6110,6120,6130,6140,6150,6160)
          AND COALESCE((
              (m.`id`=6100 AND m.`name`='运营概览' AND m.`permission`='' AND m.`type`=2
                AND m.`sort`=1 AND m.`parent_id`=6000 AND m.`path`='operations'
                AND m.`icon`='dashboard' AND m.`component`='bar/operations/index'
                AND m.`component_name` IS NULL AND m.`status`=0 AND m.`visible`=b'1'
                AND m.`keep_alive`=b'1' AND m.`always_show`=b'0' AND m.`deleted`=b'0') OR
              (m.`id`=6110 AND m.`name`='会员资产' AND m.`permission`='' AND m.`type`=2
                AND m.`sort`=2 AND m.`parent_id`=6000 AND m.`path`='members'
                AND m.`icon`='user' AND m.`component`='bar/members/index'
                AND m.`component_name` IS NULL AND m.`status`=0 AND m.`visible`=b'1'
                AND m.`keep_alive`=b'1' AND m.`always_show`=b'0' AND m.`deleted`=b'0') OR
              (m.`id`=6120 AND m.`name`='存酒' AND m.`permission`='' AND m.`type`=2
                AND m.`sort`=3 AND m.`parent_id`=6000 AND m.`path`='wine'
                AND m.`icon`='beer' AND m.`component`='bar/wine/index'
                AND m.`component_name` IS NULL AND m.`status`=0 AND m.`visible`=b'1'
                AND m.`keep_alive`=b'1' AND m.`always_show`=b'0' AND m.`deleted`=b'0') OR
              (m.`id`=6130 AND m.`name`='订单权益' AND m.`permission`='' AND m.`type`=2
                AND m.`sort`=4 AND m.`parent_id`=6000 AND m.`path`='fulfillment'
                AND m.`icon`='goods' AND m.`component`='bar/fulfillment/index'
                AND m.`component_name` IS NULL AND m.`status`=0 AND m.`visible`=b'1'
                AND m.`keep_alive`=b'1' AND m.`always_show`=b'0' AND m.`deleted`=b'0') OR
              (m.`id`=6140 AND m.`name`='日结管理' AND m.`permission`='' AND m.`type`=2
                AND m.`sort`=5 AND m.`parent_id`=6000 AND m.`path`='settlement'
                AND m.`icon`='date' AND m.`component`='bar/settlement/index'
                AND m.`component_name` IS NULL AND m.`status`=0 AND m.`visible`=b'1'
                AND m.`keep_alive`=b'1' AND m.`always_show`=b'0' AND m.`deleted`=b'0') OR
              (m.`id`=6150 AND m.`name`='赛季与赛事' AND m.`permission`='' AND m.`type`=2
                AND m.`sort`=6 AND m.`parent_id`=6000 AND m.`path`='competition'
                AND m.`icon`='trophy' AND m.`component`='bar/competition/index'
                AND m.`component_name` IS NULL AND m.`status`=0 AND m.`visible`=b'1'
                AND m.`keep_alive`=b'1' AND m.`always_show`=b'0' AND m.`deleted`=b'0') OR
              (m.`id`=6160 AND m.`name`='店内桌台' AND m.`permission`='' AND m.`type`=2
                AND m.`sort`=7 AND m.`parent_id`=6000 AND m.`path`='tables'
                AND m.`icon`='grid' AND m.`component`='bar/tables/index'
                AND m.`component_name` IS NULL AND m.`status`=0 AND m.`visible`=b'1'
                AND m.`keep_alive`=b'1' AND m.`always_show`=b'0' AND m.`deleted`=b'0')
          ), 0)=0
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='bar admin page ID collision';
    END IF;

    IF EXISTS (
        SELECT 1 FROM `system_menu`
        WHERE `parent_id`=6000 AND `path` IN ('operations','members','wine','fulfillment','settlement','competition','tables')
          AND NOT ((`id`=6100 AND `path`='operations') OR (`id`=6110 AND `path`='members')
            OR (`id`=6120 AND `path`='wine') OR (`id`=6130 AND `path`='fulfillment')
            OR (`id`=6140 AND `path`='settlement') OR (`id`=6150 AND `path`='competition') OR (`id`=6160 AND `path`='tables'))
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='bar admin page path collision';
    END IF;

    UPDATE `system_menu` SET `type`=1 WHERE `id`=6000;

    INSERT INTO `system_menu`
      (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,
       `status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
    VALUES
      (6100,'运营概览','',2,1,6000,'operations','dashboard','bar/operations/index',NULL,0,b'1',b'1',b'0','bar-admin-pages-20261017',NOW(),'bar-admin-pages-20261017',NOW(),b'0'),
      (6110,'会员资产','',2,2,6000,'members','user','bar/members/index',NULL,0,b'1',b'1',b'0','bar-admin-pages-20261017',NOW(),'bar-admin-pages-20261017',NOW(),b'0'),
      (6120,'存酒','',2,3,6000,'wine','beer','bar/wine/index',NULL,0,b'1',b'1',b'0','bar-admin-pages-20261017',NOW(),'bar-admin-pages-20261017',NOW(),b'0'),
      (6130,'订单权益','',2,4,6000,'fulfillment','goods','bar/fulfillment/index',NULL,0,b'1',b'1',b'0','bar-admin-pages-20261017',NOW(),'bar-admin-pages-20261017',NOW(),b'0'),
      (6140,'日结管理','',2,5,6000,'settlement','date','bar/settlement/index',NULL,0,b'1',b'1',b'0','bar-admin-pages-20261017',NOW(),'bar-admin-pages-20261017',NOW(),b'0'),
      (6150,'赛季与赛事','',2,6,6000,'competition','trophy','bar/competition/index',NULL,0,b'1',b'1',b'0','bar-admin-pages-20261017',NOW(),'bar-admin-pages-20261017',NOW(),b'0'),
      (6160,'店内桌台','',2,7,6000,'tables','grid','bar/tables/index',NULL,0,b'1',b'1',b'0','bar-admin-pages-20261017',NOW(),'bar-admin-pages-20261017',NOW(),b'0')
    ON DUPLICATE KEY UPDATE `id`=`id`;

    INSERT INTO `system_role_menu`
      (`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
    SELECT DISTINCT candidates.`role_id`, candidates.`page_id`, 'bar-admin-pages-20261017', NOW(),
           'bar-admin-pages-20261017', NOW(), b'0', candidates.`tenant_id`
    FROM (
        SELECT rm.`role_id`, rm.`tenant_id`, 6000 AS `page_id`
        FROM `system_role_menu` rm JOIN `system_menu` p ON p.`id`=rm.`menu_id`
        WHERE rm.`deleted`=b'0' AND p.`deleted`=b'0' AND p.`status`=0
          AND p.`id` IN (6010,6012,6014,6016,6018,6020,6022)
        UNION ALL
        SELECT rm.`role_id`, rm.`tenant_id`, 6100 AS `page_id`
        FROM `system_role_menu` rm JOIN `system_menu` p ON p.`id`=rm.`menu_id`
        WHERE rm.`deleted`=b'0' AND p.`deleted`=b'0' AND p.`status`=0
          AND p.`id` IN (6010,6012,6014,6016,6018,6020,6022)
        UNION ALL
        SELECT rm.`role_id`, rm.`tenant_id`, 6110 AS `page_id`
        FROM `system_role_menu` rm JOIN `system_menu` p ON p.`id`=rm.`menu_id`
        WHERE rm.`deleted`=b'0' AND p.`deleted`=b'0' AND p.`status`=0 AND p.`id`=6018
        UNION ALL
        SELECT rm.`role_id`, rm.`tenant_id`, 6120 AS `page_id`
        FROM `system_role_menu` rm JOIN `system_menu` p ON p.`id`=rm.`menu_id`
        WHERE rm.`deleted`=b'0' AND p.`deleted`=b'0' AND p.`status`=0 AND p.`id`=6020
        UNION ALL
        SELECT rm.`role_id`, rm.`tenant_id`, 6130 AS `page_id`
        FROM `system_role_menu` rm JOIN `system_menu` p ON p.`id`=rm.`menu_id`
        WHERE rm.`deleted`=b'0' AND p.`deleted`=b'0' AND p.`status`=0 AND p.`id`=6018
        UNION ALL
        SELECT rm.`role_id`, rm.`tenant_id`, 6140 AS `page_id`
        FROM `system_role_menu` rm JOIN `system_menu` p ON p.`id`=rm.`menu_id`
        WHERE rm.`deleted`=b'0' AND p.`deleted`=b'0' AND p.`status`=0 AND p.`id`=6016
        UNION ALL
        SELECT rm.`role_id`, rm.`tenant_id`, 6150 AS `page_id`
        FROM `system_role_menu` rm JOIN `system_menu` p ON p.`id`=rm.`menu_id`
        WHERE rm.`deleted`=b'0' AND p.`deleted`=b'0' AND p.`status`=0 AND p.`id` IN (6010,6012,6014,6016)
        UNION ALL
        SELECT rm.`role_id`, rm.`tenant_id`, 6160 AS `page_id`
        FROM `system_role_menu` rm JOIN `system_menu` p ON p.`id`=rm.`menu_id`
        WHERE rm.`deleted`=b'0' AND p.`deleted`=b'0' AND p.`status`=0 AND p.`id`=6022
    ) candidates
    JOIN `system_role` r ON r.`id`=candidates.`role_id`
    WHERE r.`status`=0 AND r.`deleted`=b'0' AND r.`tenant_id`=candidates.`tenant_id`
      AND r.`id`<>2 AND r.`code` NOT IN ('common','super_admin')
      AND NOT EXISTS (
          SELECT 1 FROM `system_role_menu` existing
          WHERE existing.`role_id`=candidates.`role_id`
            AND existing.`menu_id`=candidates.`page_id`
            AND existing.`tenant_id`=candidates.`tenant_id`
            AND existing.`deleted`=b'0'
      );

    COMMIT;
END$$
DELIMITER ;

CALL `bar_admin_pages_20261017_apply`();
DROP PROCEDURE `bar_admin_pages_20261017_apply`;
