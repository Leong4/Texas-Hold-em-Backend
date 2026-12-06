package co.yixiang.yshop.module.bar.dal.mysql;

import co.yixiang.yshop.module.bar.dal.dataobject.BarOrderRefundReservationDO;
import org.apache.ibatis.annotations.*;

@Mapper
public interface BarOrderRefundReservationMapper {
    @Select("SELECT * FROM bar_order_refund_reservation WHERE order_id=#{orderId} LIMIT 1")
    BarOrderRefundReservationDO get(@Param("orderId") String orderId);

    @Select("SELECT * FROM bar_order_refund_reservation WHERE order_id=#{orderId} LIMIT 1 FOR UPDATE")
    BarOrderRefundReservationDO lock(@Param("orderId") String orderId);

    @Insert("INSERT INTO bar_order_refund_reservation " +
            "(order_id,out_refund_no,status,original_grant_status,plan_json,assets_reserved,last_error) " +
            "VALUES(#{orderId},#{outRefundNo},#{status},#{originalGrantStatus},#{planJson},#{assetsReserved},#{lastError})")
    int insert(BarOrderRefundReservationDO row);

    @Update("UPDATE bar_order_refund_reservation SET out_refund_no=#{outRefundNo},status=#{status}, " +
            "original_grant_status=#{originalGrantStatus},plan_json=#{planJson},assets_reserved=#{assetsReserved}, " +
            "last_error=#{lastError},update_time=CURRENT_TIMESTAMP WHERE order_id=#{orderId}")
    int update(BarOrderRefundReservationDO row);
}
