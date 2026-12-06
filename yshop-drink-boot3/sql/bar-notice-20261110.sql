-- 店内活动公告（2026-11-10 店主拍板：工作台发布海报，小程序公告栏拉取展示）
-- 表结构与 bar_* 家族一致（BaseDO 审计列 + deleted 软删）；菜单/授权行与 6100 系列同构（父 6000）。
-- 幂等：全部 IF NOT EXISTS / WHERE NOT EXISTS，可重复执行。

CREATE TABLE IF NOT EXISTS `bar_notice` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `shop_id` bigint NOT NULL COMMENT '门店',
  `title` varchar(60) NOT NULL COMMENT '标题',
  `kicker` varchar(20) NOT NULL DEFAULT 'POSTER' COMMENT '眉题',
  `img` varchar(500) NOT NULL COMMENT '海报图URL（infra文件上传）',
  `sort_no` int NOT NULL DEFAULT 0 COMMENT '排序（大者在前）',
  `status` tinyint NOT NULL DEFAULT 0 COMMENT '0上架 1下架',
  `creator` varchar(64) DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updater` varchar(64) DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` bit(1) NOT NULL DEFAULT b'0',
  PRIMARY KEY (`id`),
  KEY `idx_shop_status` (`shop_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='酒馆店内活动公告';

INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT 6170,'店内活动公告','',2,8,6000,'notice','','bar/notice/index',NULL,0,b'1',b'1',b'1','1',NOW(),'1',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id`=6170);

INSERT INTO `system_menu` (`id`,`name`,`permission`,`type`,`sort`,`parent_id`,`path`,`icon`,`component`,`component_name`,`status`,`visible`,`keep_alive`,`always_show`,`creator`,`create_time`,`updater`,`update_time`,`deleted`)
SELECT 6171,'公告写入','bar:notice:write',3,1,6170,'','','',NULL,0,b'1',b'1',b'1','1',NOW(),'1',NOW(),b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `id`=6171);

INSERT INTO `system_role_menu` (`role_id`,`menu_id`,`creator`,`create_time`,`updater`,`update_time`,`deleted`,`tenant_id`)
SELECT r.rid, m.mid, '1', NOW(), '1', NOW(), b'0', 1
FROM (SELECT 6001 AS rid UNION SELECT 1) r
JOIN (SELECT 6170 AS mid UNION SELECT 6171) m
WHERE NOT EXISTS (
  SELECT 1 FROM `system_role_menu` rm WHERE rm.`role_id`=r.rid AND rm.`menu_id`=m.mid AND rm.`deleted`=b'0'
);
