package co.yixiang.yshop.module.order.convert.storeorder;

import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StoreOrderConvertWaterCardExportTest {

    @Test
    void exportedCardOrderKeepsAssetAndTenthsEvenWhenCashPriceIsZero() {
        StoreOrderDO order = new StoreOrderDO();
        order.setPayPrice(BigDecimal.ZERO);
        order.setPayAsset("DRINK_CARD");
        order.setDrinkCardTenthsPayable(15L);

        var exported = StoreOrderConvert.INSTANCE.convertList02(List.of(order)).get(0);

        assertEquals(BigDecimal.ZERO, exported.getPayPrice());
        assertEquals("DRINK_CARD", exported.getPayAsset());
        assertEquals(15L, exported.getDrinkCardTenthsPayable());
    }
}
