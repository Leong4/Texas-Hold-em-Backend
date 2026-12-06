package co.yixiang.yshop.module.bar.dal.mysql.clock;

import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockDeviceDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface BarClockDeviceMapper extends BaseMapper<BarClockDeviceDO> {

    /** 绑定态（status=1）且同台号的设备——同台号唯一由应用层保证：新配对先踢旧。 */
    @Select("SELECT * FROM bar_clock_device WHERE shop_id=#{shopId} AND table_id=#{tableId} "
            + "AND status=1 LIMIT 1")
    BarClockDeviceDO selectBoundByTable(@Param("shopId") Long shopId, @Param("tableId") Long tableId);

    @Select("SELECT * FROM bar_clock_device WHERE token_hash=#{tokenHash} LIMIT 1")
    BarClockDeviceDO selectByTokenHash(@Param("tokenHash") String tokenHash);
}
