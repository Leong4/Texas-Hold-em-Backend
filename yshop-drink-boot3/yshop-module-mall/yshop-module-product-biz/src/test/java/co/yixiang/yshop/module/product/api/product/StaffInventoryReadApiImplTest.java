package co.yixiang.yshop.module.product.api.product;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.dal.mysql.storeproduct.StoreProductMapper;
import co.yixiang.yshop.module.product.dal.mysql.storeproductattrvalue.StoreProductAttrValueMapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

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

class StaffInventoryReadApiImplTest {

    private StoreProductMapper productMapper;
    private StoreProductAttrValueMapper skuMapper;
    private StaffInventoryReadApiImpl api;

    @BeforeEach
    void setUp() {
        initTableInfo(StoreProductDO.class);
        initTableInfo(StoreProductAttrValueDO.class);
        productMapper = mock(StoreProductMapper.class);
        skuMapper = mock(StoreProductAttrValueMapper.class);
        api = new StaffInventoryReadApiImpl();
        ReflectionTestUtils.setField(api, "storeProductMapper", productMapper);
        ReflectionTestUtils.setField(api, "storeProductAttrValueMapper", skuMapper);
    }

    @Test
    void returnsRealSkuStockAndCardPriceForExactShopWithStableSkuIdOrder() {
        StoreProductDO product = product(500L, 1001, "水");
        StoreProductAttrValueDO sku = sku(701L, 500L, "瓶装|常温", 4, 15);
        when(skuMapper.selectPage(any(PageParam.class), any(Wrapper.class)))
                .thenReturn(new PageResult<>(List.of(sku), 1L));
        when(productMapper.selectList(any(Wrapper.class))).thenReturn(List.of(product));
        PageParam page = page(2, 20);

        PageResult<StaffInventoryReadApi.Row> result = api.page(1001L, page);

        assertEquals(1L, result.getTotal());
        assertEquals(new StaffInventoryReadApi.Row(500L, 701L, "水", "瓶装|常温", 4, 1, 15),
                result.getList().get(0));
        var skuCaptor = org.mockito.ArgumentCaptor.forClass(Wrapper.class);
        verify(skuMapper).selectPage(eq(page), skuCaptor.capture());
        @SuppressWarnings("unchecked")
        LambdaQueryWrapper<StoreProductAttrValueDO> skuQuery =
                (LambdaQueryWrapper<StoreProductAttrValueDO>) skuCaptor.getValue();
        assertTrue(skuQuery.getSqlSegment().contains(
                "SELECT id FROM yshop_store_product WHERE shop_id = 1001 AND deleted = 0"));
        assertTrue(skuQuery.getSqlSegment().contains("ORDER BY id DESC"));

        var productCaptor = org.mockito.ArgumentCaptor.forClass(Wrapper.class);
        verify(productMapper).selectList(productCaptor.capture());
        @SuppressWarnings("unchecked")
        LambdaQueryWrapper<StoreProductDO> productQuery =
                (LambdaQueryWrapper<StoreProductDO>) productCaptor.getValue();
        assertTrue(productQuery.getSqlSegment().contains("id"));
        assertTrue(productQuery.getSqlSegment().contains("shopId"));
        assertTrue(productQuery.getSqlSegment().contains("deleted"));
        assertTrue(productQuery.getParamNameValuePairs().values().containsAll(List.of(500L, 1001L, false)));
        Set<String> fields = java.util.Arrays.stream(StaffInventoryReadApi.Row.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).collect(Collectors.toSet());
        assertEquals(Set.of("productId", "skuId", "productName", "sku", "stock", "onSale",
                "drinkCardPriceTenths"), fields);
    }

    @Test
    void returnsEmptyOutOfRangeSkuPageWithoutLoadingProducts() {
        when(skuMapper.selectPage(any(PageParam.class), any(Wrapper.class)))
                .thenReturn(new PageResult<>(List.of(), 2L));

        PageResult<StaffInventoryReadApi.Row> result = api.page(1001L, page(3, 1));

        assertEquals(2L, result.getTotal());
        assertTrue(result.getList().isEmpty());
        verify(productMapper, never()).selectList(any(Wrapper.class));
    }

    @Test
    void rejectsInvalidPageAndNeverAllowsUnboundedExport() {
        assertThrows(IllegalArgumentException.class, () -> api.page(0L, page(1, 10)));
        assertThrows(IllegalArgumentException.class, () -> api.page(1001L, page(0, 10)));
        assertThrows(IllegalArgumentException.class, () -> api.page(1001L, page(1, -1)));
        assertThrows(IllegalArgumentException.class, () -> api.page(1001L, page(1, 51)));
        verify(productMapper, never()).selectList(any(Wrapper.class));
        verify(skuMapper, never()).selectPage(any(PageParam.class), any(Wrapper.class));
    }

    @Test
    void rejectsEmptySkuRatherThanInventingAnInventoryRow() {
        when(skuMapper.selectPage(any(PageParam.class), any(Wrapper.class)))
                .thenReturn(new PageResult<>(List.of(sku(701L, 500L, " ", 4, null)), 1L));
        when(productMapper.selectList(any(Wrapper.class))).thenReturn(List.of(product(500L, 1001, "水")));

        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
    }

    @Test
    void rejectsOutOfShopOrDeletedProductsWhenRecheckingPageSkus() {
        when(skuMapper.selectPage(any(PageParam.class), any(Wrapper.class)))
                .thenReturn(new PageResult<>(List.of(sku(701L, 500L, "瓶装", 4, 10)), 1L),
                        new PageResult<>(List.of(sku(702L, 501L, "瓶装", 4, 10)), 1L));
        StoreProductDO otherShop = product(500L, 1002, "越店商品");
        StoreProductDO deleted = product(501L, 1001, "已删除商品");
        deleted.setDeleted(true);
        when(productMapper.selectList(any(Wrapper.class))).thenReturn(List.of(otherShop), List.of(deleted));

        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
    }

    @Test
    void rejectsNullStockAndNegativeDrinkCardPrice() {
        StoreProductDO product = product(500L, 1001, "水");
        when(productMapper.selectList(any(Wrapper.class))).thenReturn(List.of(product));
        when(skuMapper.selectPage(any(PageParam.class), any(Wrapper.class)))
                .thenReturn(new PageResult<>(List.of(sku(701L, 500L, "瓶装", null, 10)), 1L),
                        new PageResult<>(List.of(sku(702L, 500L, "瓶装", 4, -1)), 1L));

        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
        assertThrows(IllegalStateException.class, () -> api.page(1001L, page(1, 10)));
    }

    private static StoreProductDO product(Long id, Integer shopId, String name) {
        StoreProductDO product = new StoreProductDO();
        product.setId(id);
        product.setShopId(shopId);
        product.setStoreName(name);
        product.setIsShow(1);
        product.setDeleted(false);
        return product;
    }

    private static StoreProductAttrValueDO sku(Long id, Long productId, String sku, Integer stock,
                                                Integer drinkCardPriceTenths) {
        StoreProductAttrValueDO row = new StoreProductAttrValueDO();
        row.setId(id);
        row.setProductId(productId);
        row.setSku(sku);
        row.setStock(stock);
        row.setDrinkCardPriceTenths(drinkCardPriceTenths);
        return row;
    }

    private static PageParam page(int pageNo, int pageSize) {
        PageParam page = new PageParam();
        page.setPageNo(pageNo);
        page.setPageSize(pageSize);
        return page;
    }

    private static void initTableInfo(Class<?> type) {
        if (TableInfoHelper.getTableInfo(type) == null) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new Configuration(), "staff-product-test"), type);
        }
    }
}
