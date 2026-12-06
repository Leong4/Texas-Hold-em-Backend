package co.yixiang.yshop.module.order.api;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;

import java.time.LocalDateTime;

/** Narrow read-only order view for authorized staff integrations. */
public interface StaffOrderReadApi {

    PageResult<Row> page(Long mallShopId, PageParam page);

    record Row(String orderId, LocalDateTime createTime, String statusCode, Integer totalNum,
               String payAsset, Long payPriceFen, Long drinkCardTenthsPayable) {
    }
}
