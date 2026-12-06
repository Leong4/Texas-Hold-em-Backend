package co.yixiang.yshop.module.order.api;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StaffOrderReadApiImplTest {

    private StoreOrderMapper mapper;
    private StaffOrderReadApiImpl api;

    @BeforeEach
    void setUp() {
        initTableInfo(StoreOrderDO.class);
        mapper = mock(StoreOrderMapper.class);
        api = new StaffOrderReadApiImpl();
        ReflectionTestUtils.setField(api, "storeOrderMapper", mapper);
    }

    @Test
    void filtersExactShopAndDeletedRowsAndOrdersByDescendingId() {
        PageParam page = page(2, 20);
        when(mapper.selectPage(eq(page), any(Wrapper.class))).thenReturn(
                new PageResult<>(List.of(order("O-2", "1.25")), 1L));

        api.page(1001L, page);

        var query = org.mockito.ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).selectPage(eq(page), query.capture());
        @SuppressWarnings("unchecked")
        LambdaQueryWrapper<StoreOrderDO> wrapper = (LambdaQueryWrapper<StoreOrderDO>) query.getValue();
        String sql = wrapper.getSqlSegment();
        assertTrue(sql.contains("shopId"));
        assertTrue(sql.contains("deleted"));
        assertTrue(sql.contains("isSystemDel"));
        assertTrue(sql.contains("ORDER BY id DESC"));
        assertTrue(wrapper.getParamNameValuePairs().values().containsAll(List.of(1001L, false, 1)));
    }

    @Test
    void mapsExactFenCashDefaultAndStableStatusWithoutPersonalFields() {
        StoreOrderDO order = order("O-1", "12.50");
        order.setCreateTime(LocalDateTime.of(2026, 10, 19, 12, 30));
        order.setPaid(1);
        order.setStatus(0);
        order.setRefundStatus(0);
        order.setTotalNum(3);
        order.setPayAsset(null);
        order.setDrinkCardTenthsPayable(15L);
        when(mapper.selectPage(any(PageParam.class), any(Wrapper.class)))
                .thenReturn(new PageResult<>(List.of(order), 1L));

        StaffOrderReadApi.Row row = api.page(1001L, page(1, 10)).getList().get(0);

        assertEquals("O-1", row.orderId());
        assertEquals(1_250L, row.payPriceFen());
        assertEquals("CASH", row.payAsset());
        assertEquals("PAID_UNSHIPPED", row.statusCode());
        assertEquals(15L, row.drinkCardTenthsPayable());
        Set<String> components = java.util.Arrays.stream(StaffOrderReadApi.Row.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).collect(Collectors.toSet());
        assertEquals(Set.of("orderId", "createTime", "statusCode", "totalNum", "payAsset",
                "payPriceFen", "drinkCardTenthsPayable"), components);
    }

    @Test
    void rejectsInvalidScopeAndUnboundedPageBeforeQuery() {
        assertThrows(IllegalArgumentException.class, () -> api.page(0L, page(1, 10)));
        assertThrows(IllegalArgumentException.class, () -> api.page(1001L, page(0, 10)));
        assertThrows(IllegalArgumentException.class, () -> api.page(1001L, page(1, -1)));
        assertThrows(IllegalArgumentException.class, () -> api.page(1001L, page(1, 51)));
        verify(mapper, never()).selectPage(any(PageParam.class), any(Wrapper.class));
    }

    @Test
    void rejectsPayPriceThatCannotBeRepresentedExactlyInFen() {
        StoreOrderDO invalid = order("O-3", "1.001");
        when(mapper.selectPage(any(PageParam.class), any(Wrapper.class)))
                .thenReturn(new PageResult<>(List.of(invalid), 1L));

        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
    }

    @Test
    void rejectsRowsFromAnotherShopAndBothDeletionMechanisms() {
        StoreOrderDO wrongShop = order("O-4", "1.00");
        wrongShop.setShopId(1002L);
        StoreOrderDO customerDeleted = order("O-5", "1.00");
        customerDeleted.setDeleted(true);
        StoreOrderDO systemDeleted = order("O-6", "1.00");
        systemDeleted.setIsSystemDel(1);
        when(mapper.selectPage(any(PageParam.class), any(Wrapper.class)))
                .thenReturn(new PageResult<>(List.of(wrongShop), 1L),
                        new PageResult<>(List.of(customerDeleted), 1L),
                        new PageResult<>(List.of(systemDeleted), 1L));

        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
    }

    private static PageParam page(int pageNo, int pageSize) {
        PageParam page = new PageParam();
        page.setPageNo(pageNo);
        page.setPageSize(pageSize);
        return page;
    }

    private static StoreOrderDO order(String orderId, String payPrice) {
        StoreOrderDO order = new StoreOrderDO();
        order.setOrderId(orderId);
        order.setPayPrice(new BigDecimal(payPrice));
        order.setPaid(0);
        order.setStatus(0);
        order.setRefundStatus(0);
        order.setIsSystemDel(0);
        order.setShopId(1001L);
        order.setDeleted(false);
        return order;
    }

    private static void initTableInfo(Class<?> type) {
        if (TableInfoHelper.getTableInfo(type) == null) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new Configuration(), "staff-order-test"), type);
        }
    }
}
