package co.yixiang.yshop.module.bar.dal.mysql;

import org.apache.ibatis.annotations.*;
import java.util.List;
import java.util.Map;

/**
 * 订单联动发放的只读查询：直读上游订单表（不改不写），耦合点已在交接文档声明。
 */
@Mapper
public interface BarOrderQueryMapper {

    /** 已支付订单的会员与门店；未支付/不存在返回 null */
    String PAID_ORDER = "SELECT o.uid, (SELECT MIN(b.id) FROM bar_shop b WHERE b.mall_shop_id=o.shop_id " +
            "AND b.status=0 HAVING COUNT(*)=1) AS shop_id, o.pay_asset, o.drink_card_shop_id AS frozen_bar_shop_id " +
            "FROM yshop_store_order o WHERE o.order_id=#{orderId} AND o.paid=1 AND o.refund_status=0 " +
            "AND o.status>=0 AND o.deleted=0 AND o.is_system_del=0 LIMIT 1";

    @Select(PAID_ORDER)
    Map<String, Object> findPaidOrder(@Param("orderId") String orderId);

    @Select(PAID_ORDER + " FOR UPDATE")
    Map<String, Object> lockPaidOrder(@Param("orderId") String orderId);

    @Select("SELECT o.uid,(SELECT MIN(b.id) FROM bar_shop b WHERE b.mall_shop_id=o.shop_id " +
            "AND b.status=0 HAVING COUNT(*)=1) AS shop_id,o.shop_id AS mall_shop_id,o.pay_asset, " +
            "o.drink_card_shop_id AS frozen_bar_shop_id,o.drink_card_tenths_payable " +
            "FROM yshop_store_order o WHERE o.order_id=#{orderId} AND o.paid=1 AND o.refund_status IN (0,1) " +
            "AND o.status>=0 AND o.deleted=0 AND o.is_system_del=0 LIMIT 1 FOR UPDATE")
    Map<String, Object> lockRefundPaidOrder(@Param("orderId") String orderId);

    @Select("SELECT COUNT(*) FROM yshop_store_product p JOIN bar_shop b ON b.mall_shop_id=p.shop_id " +
            "WHERE p.id=#{productId} AND b.id=#{shopId} AND b.status=0 AND p.deleted=0 " +
            "AND (SELECT COUNT(*) FROM bar_shop x WHERE x.mall_shop_id=p.shop_id AND x.status=0)=1")
    int productExists(@Param("shopId") Long shopId, @Param("productId") Long productId);

    /** 订单内商品与件数 */
    @Select("SELECT product_id, SUM(number) AS num FROM yshop_store_order_cart_info " +
            "WHERE order_id=#{orderId} GROUP BY product_id")
    List<Map<String, Object>> orderItems(@Param("orderId") String orderId);
}
