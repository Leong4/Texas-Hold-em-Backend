package co.yixiang.yshop.module.bar.dal.mysql;

import org.apache.ibatis.annotations.*;

/**
 * 调度开关持久化：复用上游系统参数表 infra_config（键值形态，未改上游结构与代码）。
 */
@Mapper
public interface BarConfigMapper {

    @Select("SELECT value FROM infra_config WHERE config_key=#{key} AND deleted=0 LIMIT 1")
    String selectValue(@Param("key") String key);

    @Insert("INSERT INTO infra_config(category, type, name, config_key, value, visible, creator, create_time, updater, update_time, deleted) " +
            "VALUES('bar', 2, '酒馆设置', #{key}, #{value}, 1, '1', NOW(), '1', NOW(), 0)")
    int insertValue(@Param("key") String key, @Param("value") String value);

    @Update("UPDATE infra_config SET value=#{value}, update_time=NOW() WHERE config_key=#{key} AND deleted=0")
    int updateValue(@Param("key") String key, @Param("value") String value);

    /**
     * #022/#023 周期规则变更操作记录（bar_rank_period_config_log）。
     * 记录每次保存的配置快照与操作人；历史榜单不重算，此表仅审计用。
     */
    @Insert("INSERT INTO bar_rank_period_config_log(config_snapshot, creator, create_time) "
            + "VALUES(#{snapshot}, #{creator}, NOW())")
    int insertPeriodConfigLog(@Param("snapshot") String snapshot, @Param("creator") String creator);
}
