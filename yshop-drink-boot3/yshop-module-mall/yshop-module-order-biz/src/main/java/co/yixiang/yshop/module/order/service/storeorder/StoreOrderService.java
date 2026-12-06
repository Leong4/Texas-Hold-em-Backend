package co.yixiang.yshop.module.order.service.storeorder;

import java.math.BigDecimal;
import java.util.*;
import jakarta.validation.*;
import co.yixiang.yshop.module.order.controller.admin.storeorder.vo.*;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.framework.common.pojo.PageResult;

/**
 * 订单 Service 接口
 *
 * @author yshop
 */
import java.time.LocalDate;
import java.util.Map;

public interface StoreOrderService {

    /**
     * 方案二：按店过滤统计（口径全部为可直接追溯的 SQL WHERE 条件）。
     * todayOrders=today00:00后创建；paidToday=其上paid=1；pendingFulfillment=paid=1 AND status=0 AND refund_status=0；
     * refunding=refund_status=1；todayRevenue=今日pay_time且paid=1的pay_price合计（分）。
     */
    Map<String, Object> getShopOrderCount(Long shopId, LocalDate today);

    /**
     * 按店订单状态分布（复合状态 StoreOrderStatusCode 分组计数，未删订单）；
     * rows=[{key,label,orders}]（枚举固定顺序，UNKNOWN 殿后）、total=未删订单总数、
     * refundPendingReview=本店退款单中 SUBMITTED（已提交待核对）笔数。
     */
    Map<String, Object> getShopStatusCount(Long shopId);

    /**
     * 按日趋势（账期口径，对齐德酒 sales/daily_business）：from..to 每日一行（缺数据日补零），
     * day={date,orders,paid,validOrders,grossFen,refundFen,netFen}；退款归属订单创建日；
     * 跨度由调用方限制（含 1..90 校验），generatedAt 为数据生成时间。
     */
    Map<String, Object> getShopDailyTrend(Long shopId, LocalDate from, LocalDate to);

    /**
     * 商品排行（德酒 product_rankings 同构）：范围内已付订单按商品聚合，
     * period_by_quantity 按 quantity 降序 top10、period_by_sales 按 salesFen 降序 top10；
     * 行={productId,title,quantity,orders,salesFen}。
     */
    Map<String, Object> getShopProductRanking(Long shopId, LocalDate from, LocalDate to);

    /**
     * 创建订单
     *
     * @param createReqVO 创建信息
     * @return 编号
     */
    Long createStoreOrder(@Valid StoreOrderCreateReqVO createReqVO);

    /**
     * 更新订单
     *
     * @param updateReqVO 更新信息
     */
    void updateStoreOrder(@Valid StoreOrderUpdateReqVO updateReqVO);

    /**
     * 删除订单
     *
     * @param id 编号
     */
    void deleteStoreOrder(Long id);

    /**
     * 订单线下支付
     *
     * @param id 编号
     */
    void payStoreOrder(Long id);

    /**
     * 确认收货
     *
     * @param id 编号
     */
    void takeStoreOrder(Long id);

    /**
     * 获得订单
     *
     * @param id 编号
     * @return 订单
     */
    StoreOrderRespVO getStoreOrder(Long id);

    /**
     * 获得订单列表
     *
     * @param ids 编号
     * @return 订单列表
     */
    List<StoreOrderDO> getStoreOrderList(Collection<Long> ids);

    /**
     * 获得订单分页
     *
     * @param pageReqVO 分页查询
     * @return 订单分页
     */
    PageResult<StoreOrderRespVO> getStoreOrderPage(StoreOrderPageReqVO pageReqVO);

    /**
     * 获得订单列表, 用于 Excel 导出
     *
     * @param exportReqVO 查询条件
     * @return 订单列表
     */
    List<StoreOrderDO> getStoreOrderList(StoreOrderExportReqVO exportReqVO);

    /**
     * 确认订单退款
     *
     * @param id 单号
     * @param price   金额
     * @param type    ShopCommonEnum
     * @param salesId 售后id
     */
    void orderRefund(Long id, BigDecimal price, Integer type, Long salesId);

    /** Admin refund entry called after controller scope authorization; rechecks that shop under its final row lock. */
    void orderRefundScoped(Long id, BigDecimal price, Integer type, Long salesId, Long authorizedShopId);

    /**
     * 管理端主动退款（全额/部分）：金额全链路用分。
     * 微信 V3 走部分退款状态机；水卡走退卡；余额单退回余额。
     * 优惠券/积分/库存只在累计退完时回收；每次退款写审计（操作人/原因/金额/结果）。
     */
    void orderRefundPartialScoped(Long id, long refundAmountFen, String refundReason, String refundReasonRemark,
                                  Long operatorAdminId, String operatorName, Long authorizedShopId);

    /**
     * 订单30s内通知
     * @return
     */
    Long orderNotice();



}
