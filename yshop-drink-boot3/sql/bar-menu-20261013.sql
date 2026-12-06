-- =====================================================================
-- bar 模块菜单权限点（生产/测试库 RBAC 前置件）2026-10-13
-- 前提：system_menu 最大 id < 6000（当前 2313，占用 6000-6022 前请先核对）
-- 执行后：在管理后台「角色管理」为店员角色勾选对应按钮，即可通过 BarAccess
--        的 hasPermission 校验（非 super_admin 还需配置 yshop.bar.access.admin-shops）。
-- 幂等性：按固定 id INSERT，重复执行会主键冲突报错（视为已执行过）。
-- =====================================================================

INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`) VALUES
(6000, '酒馆管理', '',        2, 90,   0,    'bar',  'beer', '',         NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6010, '赛季查询', 'bar:season:read',     3, 1,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6011, '赛季写入', 'bar:season:write',    3, 2,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6012, '规则查询', 'bar:rule:read',       3, 3,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6013, '规则写入', 'bar:rule:write',      3, 4,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6014, '赛事查询', 'bar:tournament:read', 3, 5,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6015, '赛事写入', 'bar:tournament:write',3, 6,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6016, '段位查询', 'bar:score:read',      3, 7,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6017, '段位写入', 'bar:score:write',     3, 8,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6018, '资产查询', 'bar:asset:read',      3, 9,  6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6019, '资产写入', 'bar:asset:write',     3, 10, 6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6020, '存酒查询', 'bar:wine:read',       3, 11, 6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6021, '存酒写入', 'bar:wine:write',      3, 12, 6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0'),
(6022, '桌台写入', 'bar:table:write',     3, 13, 6000, '', '', '', NULL, 0, b'1', b'1', b'1', '1', NOW(), '1', NOW(), b'0');

-- 可选：把全部 bar 权限点授予「门店角色」（role id=2, code=common）——按需取消注释
-- INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
-- SELECT 2, m.`id`, '1', NOW(), '1', NOW(), b'0' FROM `system_menu` m
-- WHERE m.`id` BETWEEN 6000 AND 6022
--   AND NOT EXISTS (SELECT 1 FROM `system_role_menu` r WHERE r.`role_id`=2 AND r.`menu_id`=m.`id`);
