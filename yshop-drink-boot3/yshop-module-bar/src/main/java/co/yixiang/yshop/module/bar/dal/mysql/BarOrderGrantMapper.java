package co.yixiang.yshop.module.bar.dal.mysql;

import co.yixiang.yshop.module.bar.dal.dataobject.BarOrderGrantDO;
import org.apache.ibatis.annotations.*;

@Mapper
public interface BarOrderGrantMapper {
    @Select("SELECT * FROM bar_order_grant WHERE order_id=#{orderId}")
    BarOrderGrantDO get(@Param("orderId") String orderId);

    @Insert("INSERT INTO bar_order_grant(order_id,shop_id,user_id,plan_json,auto_allowed,status,last_error) " +
            "VALUES(#{orderId},#{shopId},#{userId},#{planJson},#{autoAllowed},#{status},#{lastError})")
    void insert(BarOrderGrantDO row);

    @Update("UPDATE bar_order_grant SET plan_json=#{planJson},status=#{status},last_error=#{lastError}, " +
            "update_time=CURRENT_TIMESTAMP WHERE order_id=#{orderId} AND plan_json IS NULL")
    void freeze(BarOrderGrantDO row);

    @Update("UPDATE bar_order_grant SET status=#{status},last_error=#{error},update_time=CURRENT_TIMESTAMP " +
            "WHERE order_id=#{orderId} AND status NOT IN ('SUCCESS','LEGACY_REVIEW')")
    void outcome(@Param("orderId") String orderId, @Param("status") String status, @Param("error") String error);
}
