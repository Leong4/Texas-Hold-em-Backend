package co.yixiang.yshop.module.order.dal.mysql.storeorder;

import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderRefundLogDO;
import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
public interface StoreOrderRefundLogMapper {

    @Insert("INSERT INTO yshop_store_order_refund_log " +
            "(order_id,order_pk,out_refund_no,channel,refund_amount_fen,amount_total_fen,refund_reason,refund_reason_remark," +
            "operator_admin_id,operator_name,status,wechat_refund_id,result_msg) " +
            "VALUES(#{orderId},#{orderPk},#{outRefundNo},#{channel},#{refundAmountFen},#{amountTotalFen},#{refundReason}," +
            "#{refundReasonRemark},#{operatorAdminId},#{operatorName},#{status},#{wechatRefundId},#{resultMsg})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(StoreOrderRefundLogDO row);

    @Update("UPDATE yshop_store_order_refund_log SET status=#{status},wechat_refund_id=#{wechatRefundId}," +
            "result_msg=#{resultMsg},update_time=CURRENT_TIMESTAMP WHERE out_refund_no=#{outRefundNo} AND deleted=0")
    int finishByOutRefundNo(@Param("outRefundNo") String outRefundNo, @Param("status") String status,
                            @Param("wechatRefundId") String wechatRefundId, @Param("resultMsg") String resultMsg);

    @Select("SELECT * FROM yshop_store_order_refund_log WHERE order_id=#{orderId} AND deleted=0 ORDER BY id DESC")
    List<StoreOrderRefundLogDO> selectByOrderId(@Param("orderId") String orderId);

    @Select("SELECT * FROM yshop_store_order_refund_log WHERE deleted=0 ORDER BY id DESC")
    List<StoreOrderRefundLogDO> selectAll();

    /** 指定订单主键集合的退款成功金额合计（分）；空集合调用方自行短路，不落此处。 */
    @Select("<script>SELECT COALESCE(SUM(refund_amount_fen),0) FROM yshop_store_order_refund_log " +
            "WHERE deleted=0 AND status='SUCCEEDED' AND order_pk IN " +
            "<foreach collection='orderPks' item='pk' open='(' separator=',' close=')'>#{pk}</foreach>" +
            "</script>")
    Long selectSucceededFenByOrderPks(@Param("orderPks") List<Long> orderPks);

    /** 本店退款单中仍处于 SUBMITTED（已提交待核对）状态的笔数；join 订单限定门店归属。 */
    @Select("SELECT COUNT(*) FROM yshop_store_order_refund_log l " +
            "JOIN yshop_store_order o ON o.id = l.order_pk " +
            "WHERE l.deleted=0 AND l.status='SUBMITTED' AND o.shop_id=#{shopId} AND o.deleted=0")
    Long selectSubmittedCountByShop(@Param("shopId") Long shopId);

    /** 指定订单主键集合的退款成功金额，按订单分组返回（order_pk, fen）；退款归属订单日口径的数据源。 */
    @Select("<script>SELECT order_pk AS orderPk, COALESCE(SUM(refund_amount_fen),0) AS fen " +
            "FROM yshop_store_order_refund_log WHERE deleted=0 AND status='SUCCEEDED' AND order_pk IN " +
            "<foreach collection='orderPks' item='pk' open='(' separator=',' close=')'>#{pk}</foreach>" +
            " GROUP BY order_pk</script>")
    List<java.util.Map<String, Object>> selectSucceededFenGroupedByOrder(@Param("orderPks") List<Long> orderPks);
}
