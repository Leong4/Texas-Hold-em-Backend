package co.yixiang.yshop.module.product.service.storeproduct;

import co.yixiang.yshop.module.product.service.storeproduct.dto.*;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.service.storeproductattr.StoreProductAttrServiceImpl;
import co.yixiang.yshop.module.product.service.storeproductattrresult.StoreProductAttrResultService;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WaterCardPriceCompatibilityTest {
    @Test void jsonDistinguishesMissingFromExplicitNullAndZero() throws Exception {
        var json=new ObjectMapper();
        assertFalse(json.readValue("{}",ProductFormatDto.class).isDrinkCardPriceSupplied());
        assertTrue(json.readValue("{\"drinkCardPriceTenths\":null}",ProductFormatDto.class).isDrinkCardPriceSupplied());
        assertEquals(0,json.readValue("{\"drinkCardPriceTenths\":0}",ProductFormatDto.class).getDrinkCardPriceTenths());
        assertFalse(json.writeValueAsString(new ProductFormatDto()).contains("drinkCardPriceSupplied"));
    }
    @Test void oldSavePreservesSkuPriceExplicitNullClearsAndNegativeFailsBeforeWrites() {
        var values=mock(StoreProductAttrValueService.class);var result=mock(StoreProductAttrResultService.class);
        var service=spy(new StoreProductAttrServiceImpl());
        ReflectionTestUtils.setField(service,"storeProductAttrValueService",values);
        ReflectionTestUtils.setField(service,"storeProductAttrResultService",result);
        var groups=mock(co.yixiang.yshop.module.product.dal.mysql.storeproductattr.StoreProductAttrMapper.class);
        var valueMapper=mock(co.yixiang.yshop.module.product.dal.mysql.storeproductattrvalue.StoreProductAttrValueMapper.class);
        ReflectionTestUtils.setField(service,"storeProductAttrMapper",groups);
        ReflectionTestUtils.setField(service,"storeProductAttrValueMapper",valueMapper);
        for(Class<?> type:List.of(co.yixiang.yshop.module.product.dal.dataobject.storeproductattr.StoreProductAttrDO.class,StoreProductAttrValueDO.class)) {
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                    new org.apache.ibatis.builder.MapperBuilderAssistant(new com.baomidou.mybatisplus.core.MybatisConfiguration(),"synthetic"),type);
        }
        var old=StoreProductAttrValueDO.builder().id(10L).productId(77L).sku("默认").unique("synthetic").drinkCardPriceTenths(15).build();
        when(values.getOne(any())).thenReturn(old);
        doReturn(true).when(service).saveBatch(anyCollection());
        var captured=new ArrayList<Integer>();
        when(values.saveBatch(anyCollection())).thenAnswer(call->{
            Collection<StoreProductAttrValueDO> rows=call.getArgument(0);captured.add(rows.iterator().next().getDrinkCardPriceTenths());return true;
        });
        var group=FromatDetailDto.builder().value("规格").detail(List.of("默认")).build();
        var row=new ProductFormatDto();row.setDetail(Map.of("规格","默认"));
        service.insertYxStoreProductAttr(List.of(group),List.of(row),77L);
        row.setDrinkCardPriceTenths(null);service.insertYxStoreProductAttr(List.of(group),List.of(row),77L);
        row.setDrinkCardPriceTenths(0);service.insertYxStoreProductAttr(List.of(group),List.of(row),77L);
        assertEquals(Arrays.asList(15,null,0),captured);
        row.setDrinkCardPriceTenths(-1);assertThrows(RuntimeException.class,()->service.insertYxStoreProductAttr(List.of(group),List.of(row),77L));
        verify(groups,times(3)).delete(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
    }
}
