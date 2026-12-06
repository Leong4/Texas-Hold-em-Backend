package co.yixiang.yshop.module.order.enums;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A5 稳定状态码映射：与既有 handleOrderStatus 中文文案逐条对齐，
 * 未覆盖组合从空串改为 UNKNOWN（按钮切码后行为等价，显示更诚实）。
 */
class StoreOrderStatusCodeTest {

    @Test void legacyChineseLabelsStayAligned() {
        assertEquals(StoreOrderStatusCode.DELETED, StoreOrderStatusCode.codeOf(1, 0, 0, 1));
        assertEquals(StoreOrderStatusCode.UNPAID, StoreOrderStatusCode.codeOf(0, 0, 0, 0));
        assertEquals(StoreOrderStatusCode.PAID_UNSHIPPED, StoreOrderStatusCode.codeOf(1, 0, 0, 0));
        assertEquals(StoreOrderStatusCode.SHIPPED, StoreOrderStatusCode.codeOf(1, 1, 0, 0));
        assertEquals(StoreOrderStatusCode.TO_REVIEW, StoreOrderStatusCode.codeOf(1, 2, 0, 0));
        assertEquals(StoreOrderStatusCode.COMPLETED, StoreOrderStatusCode.codeOf(1, 3, 0, 0));
        assertEquals(StoreOrderStatusCode.REFUNDED, StoreOrderStatusCode.codeOf(1, 2, 2, 0));
        assertEquals(StoreOrderStatusCode.REFUNDING, StoreOrderStatusCode.codeOf(1, 0, 1, 0));
    }

    @Test void refundBranchesKeepLegacyPriority() {
        // paid=1, status=2, refund=2 命中已退款（与旧实现一致，refund 分支晚于待评价但条件互斥）。
        assertEquals(StoreOrderStatusCode.REFUNDED, StoreOrderStatusCode.codeOf(1, 2, 2, 0));
        // 已删除优先于一切（与旧实现一致）。
        assertEquals(StoreOrderStatusCode.DELETED, StoreOrderStatusCode.codeOf(0, 0, 1, 1));
        assertEquals(StoreOrderStatusCode.DELETED, StoreOrderStatusCode.codeOf(1, 3, 2, 1));
    }

    @Test void uncoveredCombinationsReturnUnknownInsteadOfEmptyLabel() {
        // 旧实现这些组合返回空串；现在必须 UNKNOWN，且每个码都有非空文案。
        assertEquals(StoreOrderStatusCode.UNKNOWN, StoreOrderStatusCode.codeOf(0, 1, 0, 0));
        assertEquals(StoreOrderStatusCode.UNKNOWN, StoreOrderStatusCode.codeOf(1, 0, 3, 0));
        assertEquals(StoreOrderStatusCode.UNKNOWN, StoreOrderStatusCode.codeOf(null, null, null, null));
        for (StoreOrderStatusCode code : StoreOrderStatusCode.values()) {
            assertNotNull(code.label());
            assertTrue(!code.label().isEmpty());
        }
        assertEquals("未知状态", StoreOrderStatusCode.UNKNOWN.label());
        assertEquals("未发货", StoreOrderStatusCode.PAID_UNSHIPPED.label());
    }
}
