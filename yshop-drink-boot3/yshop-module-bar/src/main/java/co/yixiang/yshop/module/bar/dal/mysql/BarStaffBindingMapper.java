package co.yixiang.yshop.module.bar.dal.mysql;

import co.yixiang.yshop.framework.mybatis.core.mapper.BaseMapperX;
import co.yixiang.yshop.module.bar.dal.dataobject.BarStaffBindingDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface BarStaffBindingMapper extends BaseMapperX<BarStaffBindingDO> {

    /** 唯一键 uk_shop_user 含逻辑删行：upsert 前按含删行查找，命中已删行走 restore 复位。 */
    @Select("SELECT * FROM bar_staff_binding WHERE shop_id=#{shopId} AND user_id=#{userId} " +
            "AND role_type=#{roleType} LIMIT 1")
    BarStaffBindingDO includingDeleted(@Param("shopId") Long shopId, @Param("userId") Long userId,
                                       @Param("roleType") String roleType);

    @Update("UPDATE bar_staff_binding SET admin_user_id=#{adminUserId}, status=#{status}, " +
            "deleted=0, update_time=CURRENT_TIMESTAMP WHERE id=#{id}")
    int restore(@Param("id") Long id, @Param("adminUserId") Long adminUserId, @Param("status") Integer status);
}
