package co.yixiang.yshop.module.product.service.storeproduct;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.product.dal.mysql.storeproduct.StoreProductMapper;
import co.yixiang.yshop.module.product.service.storeproduct.dto.StoreProductDto;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static co.yixiang.yshop.module.product.enums.ErrorCodeConstants.STORE_PRODUCT_NOT_EXISTS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StoreProductSaveTest {
    @Test
    void editCannotInsertAnArbitraryMissingIdThroughSaveOrUpdate() {
        var mapper = mock(StoreProductMapper.class);
        var service = new StoreProductServiceImpl();
        ReflectionTestUtils.setField(service, "storeProductMapper", mapper);
        var request = new StoreProductDto();
        request.setId(123L);

        var error = assertThrows(ServiceException.class, () -> service.insertAndEditYxStoreProduct(request));
        assertEquals(STORE_PRODUCT_NOT_EXISTS.getCode(), error.getCode());
        verify(mapper).selectById(123L);
        verifyNoMoreInteractions(mapper);
    }
}
