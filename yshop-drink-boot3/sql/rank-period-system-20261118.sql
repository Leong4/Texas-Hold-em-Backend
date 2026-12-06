-- #022/#023 排行榜周期体系：配置操作记录表 + 周期配置缺省键。
-- 重复执行说明：CREATE TABLE 带 IF NOT EXISTS；infra_config 缺省键 insert 前先查重，可安全重跑。
CREATE TABLE IF NOT EXISTS bar_rank_period_config_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    config_snapshot VARCHAR(512) NOT NULL COMMENT '配置快照：cutoff/weekStartDay/yearEnabled/savedAt',
    creator VARCHAR(64) NULL COMMENT '操作人',
    create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '操作时间'
) ENGINE=InnoDB COMMENT='排行榜周期规则变更操作记录（#022/#023）';

-- 周起始日缺省键（0=周日；店主口径内测 #012）
INSERT INTO infra_config(category, type, name, config_key, value, visible, creator, create_time, updater, update_time, deleted)
SELECT 'bar', 2, '酒馆设置', 'bar.rank.week-start-day', '0', 1, '1', NOW(), '1', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM infra_config WHERE config_key='bar.rank.week-start-day' AND deleted=0);

-- 年榜开关缺省键（true）
INSERT INTO infra_config(category, type, name, config_key, value, visible, creator, create_time, updater, update_time, deleted)
SELECT 'bar', 2, '酒馆设置', 'bar.rank.year-enabled', 'true', 1, '1', NOW(), '1', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM infra_config WHERE config_key='bar.rank.year-enabled' AND deleted=0);

-- 营业日切分点缺省键（10：次日 10:00 前归前一营业日；如已存在则跳过）
INSERT INTO infra_config(category, type, name, config_key, value, visible, creator, create_time, updater, update_time, deleted)
SELECT 'bar', 2, '酒馆设置', 'bar.business-day.cutoff-hour', '10', 1, '1', NOW(), '1', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM infra_config WHERE config_key='bar.business-day.cutoff-hour' AND deleted=0);
