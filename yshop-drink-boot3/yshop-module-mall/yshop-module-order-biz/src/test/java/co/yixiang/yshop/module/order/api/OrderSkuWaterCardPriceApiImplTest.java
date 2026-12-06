package co.yixiang.yshop.module.order.api;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.dal.mysql.storeproduct.StoreProductMapper;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrderSkuWaterCardPriceApiImplTest extends BaseMockitoUnitTest {

    @Mock private StoreProductAttrValueService skuService;
    @Mock private StoreProductMapper productMapper;

    private OrderSkuWaterCardPriceApiImpl api;

    @BeforeEach
    void setUp() {
        for (Class<?> type : java.util.List.of(StoreProductAttrValueDO.class, StoreProductDO.class)) {
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                    new org.apache.ibatis.builder.MapperBuilderAssistant(
                            new com.baomidou.mybatisplus.core.MybatisConfiguration(), "sku-card-price-test"), type);
        }
        api = new OrderSkuWaterCardPriceApiImpl();
        ReflectionTestUtils.setField(api, "skuService", skuService);
        ReflectionTestUtils.setField(api, "productMapper", productMapper);
    }

    @Test
    void updatesOnlyTheRequestedSkuAfterCheckingItsProductShopAndAllowsClearing() {
        StoreProductAttrValueDO sku = new StoreProductAttrValueDO();
        sku.setId(71L);
        sku.setProductId(81L);
        StoreProductDO product = new StoreProductDO();
        product.setId(81L);
        product.setShopId(2);
        when(skuService.getOne(any(Wrapper.class))).thenReturn(sku);
        when(productMapper.selectOne(any(Wrapper.class))).thenReturn(product);
        when(skuService.update(any(Wrapper.class))).thenReturn(true);

        api.update(2L, 71L, null);

        ArgumentCaptor<Wrapper<StoreProductAttrValueDO>> update = ArgumentCaptor.forClass(Wrapper.class);
        verify(skuService).update(update.capture());
        assertTrue(update.getValue().getSqlSet().contains("drink_card_price_tenths"));
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> setValues = (java.util.Map<String, Object>)
                ReflectionTestUtils.getField(update.getValue(), "paramNameValuePairs");
        assertTrue(setValues.containsValue(null));
    }

    @Test
    void rejectsWrongShopAndNegativePriceWithoutUpdating() {
        StoreProductAttrValueDO sku = new StoreProductAttrValueDO();
        sku.setId(71L);
        sku.setProductId(81L);
        StoreProductDO product = new StoreProductDO();
        product.setId(81L);
        product.setShopId(3);
        when(skuService.getOne(any(Wrapper.class))).thenReturn(sku);
        when(productMapper.selectOne(any(Wrapper.class))).thenReturn(product);

        assertThrows(ServiceException.class, () -> api.update(2L, 71L, 4));
        assertThrows(ServiceException.class, () -> api.update(2L, 71L, -1));
        verify(skuService, never()).update(any(Wrapper.class));
    }
}
