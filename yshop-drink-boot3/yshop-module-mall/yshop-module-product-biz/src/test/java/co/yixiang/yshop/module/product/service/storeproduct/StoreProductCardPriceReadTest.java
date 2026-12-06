package co.yixiang.yshop.module.product.service.storeproduct;

import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.service.storeproduct.dto.ProductDto;
import co.yixiang.yshop.module.product.service.storeproduct.dto.ProductFormatDto;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StoreProductCardPriceReadTest {

    @Test
    @SuppressWarnings("unchecked")
    void multiSkuFormatReadsConfiguredZeroAndNewRowsDefaultToNull() {
        var values = mock(StoreProductAttrValueService.class);
        var service = new StoreProductServiceImpl();
        ReflectionTestUtils.setField(service, "storeProductAttrValueService", values);
        when(values.getOne(any())).thenReturn(StoreProductAttrValueDO.builder()
                .sku("大杯").drinkCardPriceTenths(0).build());

        Map<String, Object> configured = service.getFormatAttr(77L,
                "{\"attrs\":[{\"value\":\"规格\",\"detail\":[\"大杯\"]}]}", false);
        var configuredRows = (List<Map<String, Object>>) configured.get("value");
        assertEquals(0, configuredRows.get(0).get("drinkCardPriceTenths"));

        Map<String, Object> fresh = service.getFormatAttr(0L,
                "{\"attrs\":[{\"value\":\"规格\",\"detail\":[\"大杯\"]}]}", false);
        var freshRows = (List<Map<String, Object>>) fresh.get("value");
        assertTrue(freshRows.get(0).containsKey("drinkCardPriceTenths"));
        assertNull(freshRows.get(0).get("drinkCardPriceTenths"));
    }

    @Test
    void singleSkuInfoReturnsConfiguredWaterCardPrice() {
        var service = new StoreProductServiceImpl();
        var product = new ProductDto();
        var row = StoreProductAttrValueDO.builder()
                .image("sku.png")
                .price(BigDecimal.ZERO)
                .cost(BigDecimal.ZERO)
                .otPrice(BigDecimal.ZERO)
                .weight(BigDecimal.ZERO)
                .volume(BigDecimal.ZERO)
                .brokerage(BigDecimal.ZERO)
                .brokerageTwo(BigDecimal.ZERO)
                .pinkPrice(BigDecimal.ZERO)
                .pinkStock(0)
                .seckillPrice(BigDecimal.ZERO)
                .seckillStock(0)
                .stock(1)
                .integral(0)
                .drinkCardPriceTenths(15)
                .build();

        ReflectionTestUtils.invokeMethod(service, "productFromatNew", product, row);

        ProductFormatDto attr = product.getAttr();
        assertEquals(15, attr.getDrinkCardPriceTenths());
    }
}
