package co.yixiang.yshop.module.order.api;

/** Cross-module bridge to the bar asset ledger for confirmed order payments. */
public interface OrderDrinkCardPaymentApi {

    /** Resolve the single active bar shop mapped to a mall shop, or fail closed. */
    Long resolveBarShopId(Long mallShopId, Long userId);

    /**
     * Consume the confirmed amount only if the current unique mapping still equals the
     * bar shop frozen when the order was created. Repeated calls for one order are idempotent.
     */
    long consume(Long mallShopId, Long frozenBarShopId, Long userId,
                 long positiveTenths, String orderId);

    /** Return the exact frozen original card debit once, after a confirmed full refund. */
    long refund(Long mallShopId, Long frozenBarShopId, Long userId,
                long positiveTenths, String orderId);
}
