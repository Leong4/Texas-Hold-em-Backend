package co.yixiang.yshop.module.product.service.storeproduct;

import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.mysql.storeproduct.StoreProductMapper;
import co.yixiang.yshop.module.product.service.storeproduct.dto.StoreProductDto;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StoreProductWriteScopeTest {
    @Test void foreignProductAndMovingAnOwnedProductToForeignShopAreDeniedBeforeWrites() {
        var mapper=mock(StoreProductMapper.class);var security=mock(SecurityFrameworkService.class);
        var service=new StoreProductServiceImpl();
        ReflectionTestUtils.setField(service,"storeProductMapper",mapper);
        ReflectionTestUtils.setField(service,"security",security);
        var login=new LoginUser();login.setId(9L);login.setShopId(2L);
        var product=new StoreProductDO();product.setId(77L);product.setShopId(3);
        when(mapper.selectById(77L)).thenReturn(product);
        var request=new StoreProductDto();request.setId(77L);request.setShopId(2);
        try(var auth=mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(login);
            assertThrows(RuntimeException.class,()->service.insertAndEditYxStoreProduct(request));
            assertThrows(RuntimeException.class,()->service.onSale(77L,1));
            assertThrows(RuntimeException.class,()->service.deleteStoreProduct(77L));
            product.setShopId(2);request.setShopId(3);
            assertThrows(RuntimeException.class,()->service.insertAndEditYxStoreProduct(request));
        }
        verify(mapper,never()).updateOnsale(anyInt(),anyLong());
        verify(mapper,never()).deleteById(anyLong());
    }
    @Test void missingAuthenticationCannotSaveEvenIfRequestNamesAValidShop() {
        var service=new StoreProductServiceImpl();var request=new StoreProductDto();request.setShopId(2);
        try(var auth=mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(null);
            assertThrows(RuntimeException.class,()->service.insertAndEditYxStoreProduct(request));
        }
    }
}
