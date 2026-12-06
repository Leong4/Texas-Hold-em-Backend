package co.yixiang.yshop.module.order.dal.mysql.storeorder;

import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3RefundDO;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface WechatV3OrderRefundMapper {
    @Select("SELECT * FROM yshop_order_wechat_v3_refund WHERE out_refund_no=#{outRefundNo} LIMIT 1")
    WechatV3RefundDO getByOutRefundNo(@Param("outRefundNo") String outRefundNo);

    @Select("SELECT * FROM yshop_order_wechat_v3_refund WHERE out_refund_no=#{outRefundNo} LIMIT 1 FOR UPDATE")
    WechatV3RefundDO lockByOutRefundNo(@Param("outRefundNo") String outRefundNo);

    @Select("SELECT * FROM yshop_order_wechat_v3_refund WHERE order_id=#{orderId} ORDER BY id DESC LIMIT 1 FOR UPDATE")
    WechatV3RefundDO lockLatestByOrder(@Param("orderId") String orderId);

    /** 仍在占用退款额度的金额合计（FAILED/CLOSED 已释放额度，不计入）。 */
    @Select("SELECT COALESCE(SUM(refund_amount_fen),0) FROM yshop_order_wechat_v3_refund " +
            "WHERE order_id=#{orderId} AND status NOT IN ('FAILED','CLOSED')")
    long sumActiveFenByOrder(@Param("orderId") String orderId);

    @Select("SELECT * FROM yshop_order_wechat_v3_refund WHERE order_id=#{orderId} " +
            "AND status NOT IN ('FAILED','CLOSED') ORDER BY id")
    List<WechatV3RefundDO> selectActiveByOrder(@Param("orderId") String orderId);

    @Insert("INSERT INTO yshop_order_wechat_v3_refund " +
            "(order_id,out_refund_no,app_id,mch_id,transaction_id,refund_amount_fen,amount_total_fen,currency,status,next_query_at,query_attempts) " +
            "VALUES(#{orderId},#{outRefundNo},#{appId},#{mchId},#{transactionId},#{refundAmountFen},#{amountTotalFen},#{currency},#{status},#{nextQueryAt},0)")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(WechatV3RefundDO row);

    @Update("UPDATE yshop_order_wechat_v3_refund SET status=#{status},refund_id=#{refundId},success_time=#{successTime}, " +
            "next_query_at=#{nextQueryAt},last_error_code=#{lastErrorCode},update_time=CURRENT_TIMESTAMP WHERE id=#{id}")
    int updateFact(WechatV3RefundDO row);

    @Update("UPDATE yshop_order_wechat_v3_refund SET status=#{status},next_query_at=#{nextQueryAt}, " +
            "last_error_code=#{errorCode},update_time=CURRENT_TIMESTAMP WHERE id=#{id} " +
            "AND status IN ('PREPARED','REQUESTED','PROCESSING','UNKNOWN')")
    int markUnknown(@Param("id") Long id, @Param("status") String status,
                    @Param("nextQueryAt") LocalDateTime nextQueryAt, @Param("errorCode") String errorCode);

    @Select("SELECT * FROM yshop_order_wechat_v3_refund WHERE status IN ('PREPARED','REQUESTED','PROCESSING','UNKNOWN') " +
            "AND next_query_at<=#{now} ORDER BY next_query_at,id LIMIT #{limit}")
    List<WechatV3RefundDO> selectDue(@Param("now") LocalDateTime now, @Param("limit") int limit);
}
