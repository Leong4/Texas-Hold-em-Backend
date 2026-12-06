package co.yixiang.yshop.module.bar.dal.mysql.clock;

import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface BarClockSessionMapper extends BaseMapper<BarClockSessionDO> {

    /** 同设备最多一条未结束场次（幂等 open 用）。 */
    @Select("SELECT * FROM bar_clock_session WHERE device_id=#{deviceId} "
            + "AND status IN (1,2) ORDER BY id DESC LIMIT 1")
    BarClockSessionDO selectActiveByDevice(@Param("deviceId") Long deviceId);

    @Select("SELECT * FROM bar_clock_session WHERE device_id=#{deviceId} "
            + "AND status IN (1,2) ORDER BY id DESC LIMIT 1 FOR UPDATE")
    BarClockSessionDO lockActiveByDevice(@Param("deviceId") Long deviceId);
}
