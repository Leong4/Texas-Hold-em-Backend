package co.yixiang.yshop.module.order.api;

/** Narrow bridge for updating only one SKU's water-card exchange price. */
public interface OrderSkuWaterCardPriceApi {

    /**
     * Set a SKU's water-card price in 0.1-card units; {@code null} disables card payment.
     * The implementation must verify that the SKU belongs to a product in {@code mallShopId}.
     */
    void update(Long mallShopId, Long skuId, Integer drinkCardPriceTenths);
}
