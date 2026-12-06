package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderRefundLogMapper;
import co.yixiang.yshop.module.order.enums.StoreOrderStatusCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 方案二：按店统计口径与门店范围（默认拒绝，超管直通，店员唯一授权店自动选定）；含账期净额/环比口径。 */
class ShopOrderCountScopeTest {

    private StoreOrderMapper mapper;
    private StoreOrderRefundLogMapper refundLogMapper;
    private StoreOrderServiceImpl service;
    private DefaultAdminShopScope scope;
    private SecurityFrameworkService security;
    private MockedStatic<SecurityFrameworkUtils> loginMock;

    @BeforeEach
    void setup() {
        mapper = mock(StoreOrderMapper.class);
        refundLogMapper = mock(StoreOrderRefundLogMapper.class);
        security = mock(SecurityFrameworkService.class);
        service = new StoreOrderServiceImpl();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "storeOrderMapper", mapper);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "refundLogMapper", refundLogMapper);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "shop-count-test"),
                co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO.class);
        scope = new DefaultAdminShopScope(security);
        loginMock = mockStatic(SecurityFrameworkUtils.class);
    }

    @AfterEach
    void tearDown() {
        loginMock.close();
    }

    private StoreOrderDO paidRow(Long id, String payPrice) {
        StoreOrderDO row = new StoreOrderDO();
        row.setId(id);
        if (payPrice != null) {
            row.setPayPrice(new BigDecimal(payPrice));
        }
        row.setPaid(1);
        return row;
    }

    /**
     * 查询顺序与 StoreOrderServiceImpl#getShopOrderCount 固定耦合：
     * selectCount = 今日[orders,paid,valid] + [pending,refunding] + 昨日[orders,paid,valid]；
     * selectList = 今日账期已付行(含id) → 今日付款时间行 → 昨日账期已付行。
     */
    private void stubAll(long[] counts, StoreOrderDO todayPaidRow, StoreOrderDO payTimeRow,
                         StoreOrderDO yesterdayPaidRow, Long todayRefundFen, Long yesterdayRefundFen) {
        when(mapper.selectCount(any())).thenReturn(counts[0], counts[1], counts[2], counts[3], counts[4], counts[5], counts[6], counts[7]);
        doReturn(List.of(todayPaidRow)).doReturn(List.of(payTimeRow)).doReturn(List.of(yesterdayPaidRow))
                .when(mapper).selectList(org.mockito.ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.Wrapper<StoreOrderDO>>any());
        when(refundLogMapper.selectSucceededFenByOrderPks(any())).thenReturn(todayRefundFen, yesterdayRefundFen);
    }

    @Test
    void countSumsRevenueInFenAndLabelsScope() {
        // 今日：5 单 3 付 2 有效；账期毛额 12.50→1250，退款 250 → 净 1000；付款时间口径 1250；
        // 待履约 2、退款中 1；昨日：4 单 2 付 2 有效，毛 10.00→1000，退款 0 → 净 1000
        stubAll(new long[]{5L, 3L, 2L, 2L, 1L, 4L, 2L, 2L},
                paidRow(11L, "12.50"), paidRow(12L, "12.50"), paidRow(21L, "10.00"),
                250L, 0L);
        Map<String, Object> result = service.getShopOrderCount(1001L, LocalDate.of(2026, 10, 18));
        assertEquals(1001L, ((Number) result.get("shopId")).longValue());
        assertEquals(5L, ((Number) result.get("todayOrders")).longValue());
        assertEquals(3L, ((Number) result.get("paidToday")).longValue());
        assertEquals(2L, ((Number) result.get("validOrders")).longValue());
        assertEquals(2L, ((Number) result.get("pendingFulfillment")).longValue());
        assertEquals(1L, ((Number) result.get("refunding")).longValue());
        assertEquals(1250L, ((Number) result.get("todayRevenueFen")).longValue());
        assertEquals(1250L, ((Number) result.get("grossByOrderDateFen")).longValue());
        assertEquals(250L, ((Number) result.get("refundTodayFen")).longValue());
        assertEquals(1000L, ((Number) result.get("netRevenueFen")).longValue());
        assertEquals("2026-10-18", result.get("statDate"));
        assertTrue(result.get("generatedAt") instanceof String
                && ((String) result.get("generatedAt")).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
        @SuppressWarnings("unchecked")
        Map<String, Object> yesterday = (Map<String, Object>) result.get("yesterday");
        assertEquals(4L, ((Number) yesterday.get("orders")).longValue());
        assertEquals(1000L, ((Number) yesterday.get("grossByOrderDateFen")).longValue());
        assertEquals(0L, ((Number) yesterday.get("refundFen")).longValue());
        assertEquals(1000L, ((Number) yesterday.get("netRevenueFen")).longValue());
        @SuppressWarnings("unchecked")
        Map<String, Object> comparison = (Map<String, Object>) result.get("comparison");
        assertEquals(25.0, (Double) comparison.get("orders"), 0.001);
        assertEquals(50.0, (Double) comparison.get("paid"), 0.001);
        assertEquals(0.0, (Double) comparison.get("revenue"), 0.001);
    }

    @Test
    void refundSumUsesTodayCreatedOrderPks() {
        // 昨日行不带 id（空集合短路），确保退款汇总只被今日块调用一次
        stubAll(new long[]{2L, 2L, 2L, 0L, 0L, 0L, 0L, 0L},
                paidRow(31L, "8.00"), paidRow(32L, "8.00"), paidRow(null, "0.00"),
                500L, 0L);
        service.getShopOrderCount(1001L, LocalDate.of(2026, 10, 18));
        ArgumentCaptor<List<Long>> captor = ArgumentCaptor.forClass((Class) List.class);
        verify(refundLogMapper, times(1)).selectSucceededFenByOrderPks(captor.capture());
        assertEquals(List.of(31L), captor.getValue());
    }

    @Test
    void refundExceedingGrossStaysNegativeToExposeAnomaly() {
        // 每单退款受预览上限约束，合计超出毛额属异常数据：净额如实为负，不静默截断
        stubAll(new long[]{1L, 1L, 1L, 0L, 0L, 0L, 0L, 0L},
                paidRow(41L, "10.00"), paidRow(41L, "10.00"), paidRow(99L, "0.00"),
                1100L, 0L);
        Map<String, Object> result = service.getShopOrderCount(1001L, LocalDate.of(2026, 10, 18));
        assertEquals(1000L, ((Number) result.get("grossByOrderDateFen")).longValue());
        assertEquals(1100L, ((Number) result.get("refundTodayFen")).longValue());
        assertEquals(-100L, ((Number) result.get("netRevenueFen")).longValue());
    }

    @Test
    void emptyDayYieldsZeroesAndNullComparison() {
        StoreOrderDO empty = paidRow(null, null);
        stubAll(new long[]{0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L}, empty, empty, empty, 0L, 0L);
        Map<String, Object> result = service.getShopOrderCount(1002L, LocalDate.of(2026, 10, 18));
        assertEquals(0L, ((Number) result.get("todayRevenueFen")).longValue());
        assertEquals(0L, ((Number) result.get("netRevenueFen")).longValue());
        assertEquals(0L, ((Number) result.get("validOrders")).longValue());
        @SuppressWarnings("unchecked")
        Map<String, Object> comparison = (Map<String, Object>) result.get("comparison");
        assertNull(comparison.get("orders"));
        assertNull(comparison.get("paid"));
        assertNull(comparison.get("revenue"));
    }

    @Test
    void statusCountGroupsByCompositeCodeInEnumOrder() {
        // 5 笔未删订单：待履约/已完成/退款中/已退款/未支付 各 1；退款单 SUBMITTED 2 笔
        StoreOrderDO fulfilling = statusRow(1, 0, 0);
        StoreOrderDO completed = statusRow(1, 3, 0);
        StoreOrderDO refunding = statusRow(1, 0, 1);
        StoreOrderDO refunded = statusRow(1, 0, 2);
        StoreOrderDO unpaid = statusRow(0, 0, 0);
        doReturn(List.of(fulfilling, completed, refunding, refunded, unpaid))
                .when(mapper).selectList(org.mockito.ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.Wrapper<StoreOrderDO>>any());
        when(refundLogMapper.selectSubmittedCountByShop(1001L)).thenReturn(2L);
        Map<String, Object> result = service.getShopStatusCount(1001L);
        assertEquals(1001L, ((Number) result.get("shopId")).longValue());
        assertEquals(5L, ((Number) result.get("total")).longValue());
        assertEquals(2L, ((Number) result.get("refundPendingReview")).longValue());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        assertEquals(StoreOrderStatusCode.values().length, rows.size());
        Map<String, Long> byKey = new HashMap<>();
        for (Map<String, Object> row : rows) {
            byKey.put((String) row.get("key"), ((Number) row.get("orders")).longValue());
        }
        assertEquals(1L, byKey.get("PAID_UNSHIPPED"));
        assertEquals(1L, byKey.get("COMPLETED"));
        assertEquals(1L, byKey.get("REFUNDING"));
        assertEquals(1L, byKey.get("REFUNDED"));
        assertEquals(1L, byKey.get("UNPAID"));
        assertEquals(0L, byKey.get("SHIPPED"));
        assertEquals(0L, byKey.get("DELETED"));
        assertEquals("未发货", labelOf(rows, "PAID_UNSHIPPED"));
        assertEquals("UNKNOWN", rows.get(rows.size() - 1).get("key"));
    }

    private String labelOf(List<Map<String, Object>> rows, String key) {
        for (Map<String, Object> row : rows) {
            if (key.equals(row.get("key"))) {
                return (String) row.get("label");
            }
        }
        return "";
    }

    private StoreOrderDO statusRow(int paid, int status, int refundStatus) {
        StoreOrderDO row = new StoreOrderDO();
        row.setPaid(paid);
        row.setStatus(status);
        row.setRefundStatus(refundStatus);
        return row;
    }

    @Test
    void dailyTrendBucketsByCreateDateAndAttributesRefunds() {
        // 11-10：1 笔已付 12.50（有效）+1 笔未支付；11-12：1 笔已付 8.00 整单退款（无效），退款 300 归属 11-12
        StoreOrderDO paidValid = trendRow(1L, "12.50", 1, 0, java.time.LocalDateTime.of(2026, 11, 10, 9, 0));
        StoreOrderDO unpaidRow = trendRow(null, null, 0, 0, java.time.LocalDateTime.of(2026, 11, 10, 10, 0));
        StoreOrderDO refundedRow = trendRow(2L, "8.00", 1, 2, java.time.LocalDateTime.of(2026, 11, 12, 9, 0));
        doReturn(List.of(paidValid, unpaidRow, refundedRow))
                .when(mapper).selectList(org.mockito.ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.Wrapper<StoreOrderDO>>any());
        when(refundLogMapper.selectSucceededFenGroupedByOrder(any()))
                .thenReturn(List.of(Map.of("orderPk", 2L, "fen", 300L)));
        Map<String, Object> result = service.getShopDailyTrend(1001L,
                LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 13));
        assertEquals("2026-11-10", result.get("from"));
        assertEquals("2026-11-13", result.get("to"));
        assertTrue(result.get("generatedAt") instanceof String
                && ((String) result.get("generatedAt")).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> days = (List<Map<String, Object>>) result.get("days");
        assertEquals(4, days.size());
        assertEquals("2026-11-10", days.get(0).get("date"));
        assertEquals(2L, ((Number) days.get(0).get("orders")).longValue());
        assertEquals(1L, ((Number) days.get(0).get("validOrders")).longValue());
        assertEquals(1250L, ((Number) days.get(0).get("grossFen")).longValue());
        assertEquals(1250L, ((Number) days.get(0).get("netFen")).longValue());
        // 无数据日补零
        assertEquals(0L, ((Number) days.get(1).get("orders")).longValue());
        assertEquals(0L, ((Number) days.get(1).get("netFen")).longValue());
        // 退款日：整单退款订单计 paid 但不计有效；净额=毛额−退款
        assertEquals(1L, ((Number) days.get(2).get("paid")).longValue());
        assertEquals(0L, ((Number) days.get(2).get("validOrders")).longValue());
        assertEquals(800L, ((Number) days.get(2).get("grossFen")).longValue());
        assertEquals(300L, ((Number) days.get(2).get("refundFen")).longValue());
        assertEquals(500L, ((Number) days.get(2).get("netFen")).longValue());
        ArgumentCaptor<List<Long>> captor = ArgumentCaptor.forClass((Class) List.class);
        verify(refundLogMapper, times(1)).selectSucceededFenGroupedByOrder(captor.capture());
        assertEquals(List.of(1L, 2L), captor.getValue());
    }

    @Test
    void dailyTrendRejectsInvertedRange() {
        assertThrows(co.yixiang.yshop.framework.common.exception.ServiceException.class,
                () -> service.getShopDailyTrend(1001L, LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 10)));
    }

    private StoreOrderDO trendRow(Long id, String payPrice, int paid, int refundStatus, java.time.LocalDateTime createTime) {
        StoreOrderDO row = new StoreOrderDO();
        row.setId(id);
        if (payPrice != null) {
            row.setPayPrice(new BigDecimal(payPrice));
        }
        row.setPaid(paid);
        row.setRefundStatus(refundStatus);
        row.setCreateTime(createTime);
        return row;
    }

    @Test
    void productRankingSortsBothCalibersAndCapsTop10() {
        // 两商品：A 销量 30/金额 1000；B 销量 20/金额 9000——数量口径 A 先，金额口径 B 先
        java.util.List<java.util.Map<String, Object>> aggRows = new java.util.ArrayList<>();
        aggRows.add(java.util.Map.of("productId", 7L, "title", "商品A", "quantity", 30L, "orders", 12L, "salesFen", 100000L));
        aggRows.add(java.util.Map.of("productId", 8L, "title", "商品B", "quantity", 20L, "orders", 3L, "salesFen", 900000L));
        doReturn(aggRows).when(mapper).selectPaidProductRankingRows(
                org.mockito.ArgumentMatchers.eq(1001L), any(), any());
        Map<String, Object> result = service.getShopProductRanking(1001L,
                LocalDate.of(2026, 11, 15), LocalDate.of(2026, 11, 21));
        assertEquals("2026-11-15", result.get("from"));
        assertEquals("2026-11-21", result.get("to"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> byQuantity = (List<Map<String, Object>>) result.get("period_by_quantity");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> bySales = (List<Map<String, Object>>) result.get("period_by_sales");
        assertEquals(2, byQuantity.size());
        assertEquals(7L, ((Number) byQuantity.get(0).get("productId")).longValue());
        assertEquals(8L, ((Number) bySales.get(0).get("productId")).longValue());
        assertEquals(100000L, ((Number) byQuantity.get(0).get("salesFen")).longValue());
        assertEquals(900000L, ((Number) bySales.get(0).get("salesFen")).longValue());
        assertTrue(result.get("generatedAt") instanceof String
                && ((String) result.get("generatedAt")).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
    }

    @Test
    void productRankingRejectsInvertedRange() {
        assertThrows(co.yixiang.yshop.framework.common.exception.ServiceException.class,
                () -> service.getShopProductRanking(1001L, LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 15)));
    }

    @Test
    void defaultScopeOnlySuperAdminPassesAndHasNoAllowedShops() {
        loginMock.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(9003L);
        when(security.hasRole("super_admin")).thenReturn(false);
        assertFalse(scope.isSuperAdmin(9003L));
        assertFalse(scope.canReadGlobal(9003L));
        assertFalse(scope.canManageShop(9003L, 1001L));
        assertTrue(scope.allowedShops(9003L).isEmpty());
    }

    @Test
    void superAdminIsRecognizedThroughLoginContext() {
        loginMock.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(9001L);
        when(security.hasRole("super_admin")).thenReturn(true);
        assertTrue(scope.isSuperAdmin(9001L));
        assertTrue(scope.canReadGlobal(9001L));
        assertTrue(scope.canManageShop(9001L, 1001L));
    }
}
