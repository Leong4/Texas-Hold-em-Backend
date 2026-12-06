package co.yixiang.yshop.module.order.enums;

/**
 * 管理端订单稳定状态码（A5 映射）。
 *
 * 界面按钮不得再依赖中文 statusStr 等值比较；statusStr 仅作展示文案，
 * 由 labelOf(code) 生成。分支顺序与既有 handleOrderStatus 语义逐条对齐，
 * 未覆盖组合返回 UNKNOWN，不再返回空串。
 */
public enum StoreOrderStatusCode {

    DELETED("已删除"),
    UNPAID("未支付"),
    PAID_UNSHIPPED("未发货"),
    SHIPPED("待收货"),
    TO_REVIEW("待评价"),
    COMPLETED("已完成"),
    REFUNDING("退款中"),
    PARTIAL_REFUNDED("部分退款"),
    REFUNDED("已退款"),
    UNKNOWN("未知状态");

    private final String label;

    StoreOrderStatusCode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 与既有 handleOrderStatus 分支顺序完全一致；仅把未覆盖组合从空串改为 UNKNOWN。 */
    public static StoreOrderStatusCode codeOf(Integer payStatus, Integer status, Integer refundStatus, Integer del) {
        int paid = payStatus == null ? -1 : payStatus;
        int stat = status == null ? -1 : status;
        int refund = refundStatus == null ? -1 : refundStatus;
        if (del != null && del == 1) {
            return DELETED;
        }
        if (paid == 0 && stat == 0) {
            return UNPAID;
        }
        if (paid == 1 && stat == 0 && refund == 0) {
            return PAID_UNSHIPPED;
        }
        if (paid == 1 && stat == 1 && refund == 0) {
            return SHIPPED;
        }
        if (paid == 1 && stat == 2 && refund == 0) {
            return TO_REVIEW;
        }
        if (paid == 1 && stat == 3 && refund == 0) {
            return COMPLETED;
        }
        if (paid == 1 && refund == 2) {
            return REFUNDED;
        }
        if (paid == 1 && refund == 1) {
            return REFUNDING;
        }
        if (paid == 1 && refund == 3) {
            return PARTIAL_REFUNDED;
        }
        return UNKNOWN;
    }

    public static String labelOf(Integer payStatus, Integer status, Integer refundStatus, Integer del) {
        return codeOf(payStatus, status, refundStatus, del).label();
    }
}
