package co.yixiang.yshop.module.order.api;

/** Bar-owned reservation of order-granted assets during a full refund. */
public interface OrderRefundBenefitApi {
    enum Preparation { READY, MANUAL_REVIEW_REQUIRED }

    Preparation prepareRefund(String orderId, String outRefundNo);

    /** Persist a no-transfer manual-review barrier when order-level reversals cannot be preflighted. */
    void markManualReview(String orderId, String outRefundNo, String reason);

    /** Keep reserved gifts on a confirmed refund and return the original water-card payment if applicable. */
    void completeRefund(String orderId, String outRefundNo);

    /** Return reserved gifts only after the gateway confirms CLOSED or another terminal failure. */
    void releaseRefund(String orderId, String outRefundNo);
}
