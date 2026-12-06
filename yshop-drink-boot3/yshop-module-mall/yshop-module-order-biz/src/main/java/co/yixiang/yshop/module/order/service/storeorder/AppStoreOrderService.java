package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.module.order.controller.app.order.param.AppComputeOrderParam;
import co.yixiang.yshop.module.order.controller.app.order.param.AppOrderParam;
import co.yixiang.yshop.module.order.controller.app.order.param.AppPayParam;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppConfirmOrderVo;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentFact;
import com.baomidou.mybatisplus.spring.service.IService;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 订单 Service 接口
 *
 * @author yshop
 */
public interface AppStoreOrderService extends IService<StoreOrderDO> {



    /**
     * 订单信息
     * @param unique 唯一值或者单号
     * @param uid 用户id
     * @return YxStoreOrderQueryVo
     */
    AppStoreOrderQueryVo getOrderInfo(String unique, Long uid);


    /**
     * 创建订单
     * @param uid 用户uid
     * @param param param
     * @return map
     */
    Map<String, Object> createOrder(Long uid, AppOrderParam param);

    /** Authenticated status lookup for a permanent order-creation request. */
    Map<String, Object> getCreateStatus(Long uid, String requestId);


    /**
     * 第三方支付
     * @param param 订单
     * @param uid 用户id
     */
    Map<String, Object> pay(Long uid, AppPayParam param);


    /**
     * 余额支付
     * @param orderId 订单号
     * @param uid 用户id
     */
    void yuePay(String orderId,Long uid);

    /**
     * 支付成功后操作
     * @param orderId 订单号
     * @param payType 支付方式
     */
    void paySuccess(String orderId,String payType);

    /** Verified external receipt; amount is checked against the locked server snapshot. */
    void paySuccessNotice(PayNoticeMessage notice);

    /** Synchronous WeChat V3 success path; caller has already locked and verified the durable V3 transaction. */
    void paySuccessNoticeV3(String orderId, WechatPaymentFact fact);

    /**
     * Freeze a refund after an optional preflight of the exact coupon and stock reversals.
     * Coupon/stock preflight and reversal only apply to the final (full-completion) refund;
     * a partial refund never reclaims benefits early.
     */
    boolean prepareRefundFreeze(String orderId, long requestedFen, boolean finalRefund);

    /** Apply coupon/stock/order changes once inside the successful refund transaction. */
    void completeRefundOrder(String orderId, long thisFen, boolean finalRefund);

    /** Release a refund freeze after WeChat definitively closes the refund attempt. */
    void releaseRefundOrder(String orderId);

    /** Whether the order's coupon and stock can be safely restored for a full-completion refund. */
    boolean canRestoreCouponAndStock(StoreOrderDO order);


    /**
     * 订单列表
     * @param uid 用户id
     * @param type OrderStatusEnum
     * @param page page
     * @param limit limit
     * @return list
     */
    List<AppStoreOrderQueryVo> orderList(Long uid, int type, int page, int limit);

    /**
     * 处理订单返回的状态
     * @param order order
     * @return YxStoreOrderQueryVo
     */
    AppStoreOrderQueryVo handleOrder(AppStoreOrderQueryVo order);

    /**
     * 订单确认收货
     * @param orderId 单号
     * @param uid uid
     */
    void takeOrder(String orderId,Long uid);

    /**
     * 申请退款
     * @param explain 退款备注
     * @param Img 图片
     * @param text 理由
     * @param orderId 订单号
     * @param uid uid
     */
    void orderApplyRefund(String explain,String Img,String text,String orderId, Long uid);

    /**
     * 删除订单
     * @param orderId 单号
     * @param uid uid
     */
    void removeOrder(String orderId,Long uid);

    /**
     * 未付款取消订单
     * @param orderId 订单号
     * @param uid 用户id
     */
    void cancelOrder(String orderId,Long uid);

    /** Complete cancellation after a signed WeChat query confirmed the frozen V3 trade is CLOSED. */
    void cancelOrderAfterWechatV3Closed(String orderId, Long uid);





}
