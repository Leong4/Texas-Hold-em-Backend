package co.yixiang.yshop.module.product.api.product;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;

/** Narrow read-only inventory view for authorized staff integrations. */
public interface StaffInventoryReadApi {

    PageResult<Row> page(Long mallShopId, PageParam page);

    record Row(Long productId, Long skuId, String productName, String sku, Integer stock,
               Integer onSale, Integer drinkCardPriceTenths) {
    }
}
