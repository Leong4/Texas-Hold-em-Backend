-- 店员账号管理菜单（2026-11-11 店主需求：工作台创建全权限店员账号 / 停用启用店员）
-- 页面：yshop-drink-vue3/src/views/bar/staff/index.vue（复用 system:user、system:permission 既有接口，无后端代码改动）。
-- 本文件放在前端仓库 sql/ 目录（不动 yshop-drink-boot3 仓库）；只写不执行，由主控核对后手工执行。
-- 幂等：全部 WHERE NOT EXISTS，可重复执行；只新增行，不改既有行。菜单 6180 当前未被占用（6100 系列已用到 6171）。
-- 页面依赖既有权限：system:user:list(菜单100) / system:user:create(1002) / system:user:update(1003) /
--   system:permission:assign-user-role(1065)。super_admin 天然放行；
--   若店主日常登录角色不是 super_admin，见文末「可选块」补授权（安全决策，须主控确认后启用）。

INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT 6180,'店员账号管理','',2,9,6000,'staff','','bar/staff/index',NULL,0,b'1',b'1',b'1','1',NOW(),'1',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id`=6180);

-- 菜单授权：super_admin 与预留酒馆角色 6001(bar_staff)；与 dealer-flow-20261101.sql 同构，
-- JOIN system_role 保证角色不存在时对应行静默跳过，不产生孤儿绑定。
INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT r.rid, m.mid, '1', NOW(), '1', NOW(), b'0', 1
FROM (SELECT 1 AS rid UNION SELECT 6001) r
JOIN (SELECT 6180 AS mid) m
JOIN `system_role` sr ON sr.`id` = r.rid AND sr.`deleted` = b'0'
WHERE NOT EXISTS (
  SELECT 1 FROM `system_role_menu` rm WHERE rm.`role_id`=r.rid AND rm.`menu_id`=m.mid AND rm.`deleted`=b'0'
);

-- ------------------------------------------------ 可选块（默认注释，须主控确认后再启用）
-- 场景：店主日常登录账号不是 super_admin 时，为其角色补齐本页依赖的既有权限菜单。
-- 安全提示：system:permission:assign-user-role 可为任意账号赋予任意角色（含超级管理员），只能授予店主本人角色；
--           不要授予普通店员角色，否则店员可自行提权。
-- 用法：把下例中的角色编号 6001 替换为店主实际角色编号后整段执行。
-- INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
-- SELECT r.rid, m.mid, '1', NOW(), '1', NOW(), b'0', 1
-- FROM (SELECT 6001 AS rid) r
-- JOIN (SELECT 100 AS mid UNION SELECT 1002 UNION SELECT 1003 UNION SELECT 1065) m
-- JOIN `system_role` sr ON sr.`id` = r.rid AND sr.`deleted` = b'0'
-- WHERE NOT EXISTS (
--   SELECT 1 FROM `system_role_menu` rm WHERE rm.`role_id`=r.rid AND rm.`menu_id`=m.mid AND rm.`deleted`=b'0'
-- );
