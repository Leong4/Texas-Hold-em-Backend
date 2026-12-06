package co.yixiang.yshop.module.order.dal.mysql.storeorder;

import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3PaymentDO;
import org.apache.ibatis.annotations.*;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface WechatV3OrderPaymentMapper {
    @Select("SELECT * FROM yshop_order_wechat_v3_payment WHERE order_id=#{orderId} LIMIT 1")
    WechatV3PaymentDO getByOrder(@Param("orderId") String orderId);

    @Select("SELECT * FROM yshop_order_wechat_v3_payment WHERE out_trade_no=#{outTradeNo} LIMIT 1")
    WechatV3PaymentDO getByOutTradeNo(@Param("outTradeNo") String outTradeNo);

    @Select("SELECT * FROM yshop_order_wechat_v3_payment WHERE order_id=#{orderId} LIMIT 1 FOR UPDATE")
    WechatV3PaymentDO lockByOrder(@Param("orderId") String orderId);

    @Select("SELECT * FROM yshop_order_wechat_v3_payment WHERE out_trade_no=#{outTradeNo} LIMIT 1 FOR UPDATE")
    WechatV3PaymentDO lockByOutTradeNo(@Param("outTradeNo") String outTradeNo);

    @Insert("INSERT INTO yshop_order_wechat_v3_payment " +
            "(order_id,out_trade_no,app_id,mch_id,payer_openid_hash,amount_fen,currency,status,expires_at,next_query_at,query_attempts) " +
            "VALUES(#{orderId},#{outTradeNo},#{appId},#{mchId},#{payerOpenidHash},#{amountFen},#{currency},#{status},#{expiresAt},#{nextQueryAt},0)")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(WechatV3PaymentDO row);

    @Update("UPDATE yshop_order_wechat_v3_payment SET status=#{status},jsapi_parameters=#{jsapiParameters}, " +
            "next_query_at=#{nextQueryAt},last_error_code=#{lastErrorCode},update_time=CURRENT_TIMESTAMP " +
            "WHERE id=#{id} AND status IN ('PREPAY_REQUESTED','PREPAY_UNKNOWN','WAITING_PAYMENT')")
    int updatePrepayResult(WechatV3PaymentDO row);

    @Update("UPDATE yshop_order_wechat_v3_payment SET status=#{status},transaction_id=#{transactionId}, " +
            "success_time=#{successTime},next_query_at=#{nextQueryAt},last_error_code=#{lastErrorCode}, " +
            "update_time=CURRENT_TIMESTAMP WHERE id=#{id}")
    int updateFact(WechatV3PaymentDO row);

    @Update("UPDATE yshop_order_wechat_v3_payment SET status=#{status},next_query_at=#{nextQueryAt},query_attempts=query_attempts+1, " +
            "last_error_code=#{errorCode},update_time=CURRENT_TIMESTAMP WHERE id=#{id} " +
            "AND status IN ('PREPAY_REQUESTED','PREPAY_UNKNOWN','WAITING_PAYMENT')")
    int scheduleRetry(@Param("id") Long id, @Param("status") String status,
                      @Param("nextQueryAt") LocalDateTime nextQueryAt,
                      @Param("errorCode") String errorCode);

    @Select("SELECT * FROM yshop_order_wechat_v3_payment WHERE status IN " +
            "('PREPAY_REQUESTED','PREPAY_UNKNOWN','WAITING_PAYMENT') AND next_query_at<=#{now} " +
            "ORDER BY next_query_at,id LIMIT #{limit}")
    List<WechatV3PaymentDO> selectDue(@Param("now") LocalDateTime now, @Param("limit") int limit);
}
