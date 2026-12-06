package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import co.yixiang.yshop.module.coupon.service.couponuser.AppCouponUserService;
import co.yixiang.yshop.module.member.dal.dataobject.useraddress.UserAddressDO;
import co.yixiang.yshop.module.member.service.useraddress.AppUserAddressService;
import co.yixiang.yshop.module.order.dal.dataobject.ordernumber.OrderNumberDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.ordernumber.OrderNumberMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.controller.app.order.param.AppOrderParam;
import co.yixiang.yshop.module.order.service.storeordercartinfo.StoreOrderCartInfoService;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.service.storeproduct.AppStoreProductService;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.service.storeshop.AppStoreShopService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RBlockingDeque;
import org.redisson.api.RLock;
import org.redisson.api.RDelayedQueue;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AppStoreOrderServiceCreateSafetyTest {

    private AppStoreOrderServiceImpl service;
    private AppStoreShopService shops;
    private AppStoreProductService products;
    private StoreProductAttrValueService skuValues;
    private AppUserAddressService addresses;
    private AppCouponUserService coupons;
    private RedissonClient redisson;
    private RLock lock;
    private StoreOrderMapper storeOrders;
    private OrderNumberMapper orderNumbers;
    private StoreOrderCartInfoService cartInfo;
    private StoreOrderStatusService orderStatus;

    @BeforeEach
    void setUp() {
        service = mock(AppStoreOrderServiceImpl.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        shops = mock(AppStoreShopService.class);
        products = mock(AppStoreProductService.class);
        skuValues = mock(StoreProductAttrValueService.class);
        addresses = mock(AppUserAddressService.class);
        coupons = mock(AppCouponUserService.class);
        redisson = mock(RedissonClient.class);
        lock = mock(RLock.class);
        storeOrders = mock(StoreOrderMapper.class);
        orderNumbers = mock(OrderNumberMapper.class);
        cartInfo = mock(StoreOrderCartInfoService.class);
        orderStatus = mock(StoreOrderStatusService.class);
        ReflectionTestUtils.setField(service, "appStoreShopService", shops);
        ReflectionTestUtils.setField(service, "appStoreProductService", products);
        ReflectionTestUtils.setField(service, "storeProductAttrValueService", skuValues);
        ReflectionTestUtils.setField(service, "appUserAddressService", addresses);
        ReflectionTestUtils.setField(service, "appCouponUserService", coupons);
        ReflectionTestUtils.setField(service, "redissonClient", redisson);
        ReflectionTestUtils.setField(service, "storeOrderMapper", storeOrders);
        ReflectionTestUtils.setField(service, "baseMapper", storeOrders);
        ReflectionTestUtils.setField(service, "orderNumberMapper", orderNumbers);
        ReflectionTestUtils.setField(service, "storeOrderCartInfoService", cartInfo);
        ReflectionTestUtils.setField(service, "storeOrderStatusService", orderStatus);
        when(redisson.getLock(anyString())).thenReturn(lock);
        when(shops.getById(12L)).thenReturn(activeShop());
        when(storeOrders.insert(any(StoreOrderDO.class))).thenAnswer(invocation -> {
            invocation.<StoreOrderDO>getArgument(0).setId(101L);
            return 1;
        });
        when(orderNumbers.insert(any(OrderNumberDO.class))).thenAnswer(invocation -> {
            invocation.<OrderNumberDO>getArgument(0).setId(201L);
            return 1;
        });
        RBlockingDeque<Object> queue = mock(RBlockingDeque.class);
        RDelayedQueue<Object> delayedQueue = mock(RDelayedQueue.class);
        when(redisson.getBlockingDeque(anyString())).thenReturn(queue);
        when(redisson.getDelayedQueue(queue)).thenReturn(delayedQueue);
    }

    @Test
    void requestClaimDeadlockReturnsExplicitSameKeyRetryBeforeAnyOrderEffects() {
        var requests = mock(co.yixiang.yshop.module.order.dal.mysql.ordercreaterequest.AppOrderCreateRequestMapper.class);
        ReflectionTestUtils.setField(service, "orderCreateRequestMapper", requests);
        ReflectionTestUtils.setField(service, "tenantEnabled", false);
        when(requests.insert(any(co.yixiang.yshop.module.order.dal.dataobject.ordercreaterequest.AppOrderCreateRequestDO.class)))
                .thenThrow(new org.springframework.dao.CannotAcquireLockException("synthetic InnoDB deadlock"));
        AppOrderParam param = order("takein", "1");
        param.setRequestId("create-request-0123456789abcdef01234567");
        ServiceException result = assertThrows(ServiceException.class, () -> service.createOrder(7L, param));
        assertEquals(co.yixiang.yshop.module.order.enums.ErrorCodeConstants.ORDER_CREATE_RETRY.getCode(), result.getCode());
        verify(storeOrders, never()).insert(any(StoreOrderDO.class));
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void createRejectsZeroQuantityBeforeStockOrOrderWrites() {
        when(lock.tryLock()).thenReturn(true);
        AppOrderParam param = order("takein", "0");

        assertThrows(ServiceException.class, () -> service.createOrder(7L, param));

        verify(products, never()).checkProductStock(any(), any(), any(), any());
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void createRejectsMismatchedProductQuantityAndSkuArraysBeforeLoadingShop() {
        AppOrderParam param = order("takein", "1");
        param.setSpec(List.of());

        assertThrows(ServiceException.class, () -> service.createOrder(7L, param));

        verify(shops, never()).getById(any());
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void createRejectsDeskOrdersUntilTheyHaveARealTableBinding() {
        AppOrderParam param = order("desk", "1");
        param.setDeskNumber("A1");

        assertThrows(ServiceException.class, () -> service.createOrder(7L, param));

        verify(shops, never()).getById(any());
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void createFailsClosedWhenPreflightLockIsUnavailable() {
        when(lock.tryLock()).thenReturn(false);

        assertThrows(ServiceException.class, () -> service.createOrder(7L, order("takein", "1")));

        verify(products, never()).checkProductStock(any(), any(), any(), any());
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void createRejectsProductFromAnotherShopBeforeStockCheck() {
        when(lock.tryLock()).thenReturn(true);
        StoreProductDO product = product(99);
        when(products.getById(1L)).thenReturn(product);

        assertThrows(ServiceException.class, () -> service.createOrder(7L, order("takein", "1")));

        verify(products, never()).checkProductStock(any(), any(), any(), any());
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void disabledTakeoutIsRejectedBeforeAnyFulfillmentOrInventoryWork() {
        AppOrderParam param = order("takeout", "0");
        param.setAddressId("3");
        assertThrows(ServiceException.class, () -> service.createOrder(7L, param));
        verifyNoInteractions(addresses, products, coupons, skuValues);
    }

    @Test
    void createRejectsAddressOwnedByDifferentMember() {
        ReflectionTestUtils.setField(service, "takeoutEnabled", true);
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku());
        UserAddressDO address = new UserAddressDO();
        address.setId(3L);
        address.setUid(8L);
        when(addresses.getById(3L)).thenReturn(address);
        AppOrderParam param = order("takeout", "1");
        param.setAddressId("3");

        assertThrows(ServiceException.class, () -> service.createOrder(7L, param));

        verify(coupons, never()).getById(any());
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void createRejectsCouponOwnedByDifferentMemberWithoutClaimingIt() {
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku());
        CouponUserDO coupon = validCoupon();
        coupon.setUserId(8);
        when(coupons.getById(9)).thenReturn(coupon);
        AppOrderParam param = order("takein", "1");
        param.setCouponId("9");

        assertThrows(ServiceException.class, () -> service.createOrder(7L, param));

        verify(coupons, never()).update(any(Wrapper.class));
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void createRejectsCouponIfAtomicClaimLosesRace() {
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku());
        when(coupons.getById(9)).thenReturn(validCoupon());
        when(coupons.update(any(Wrapper.class))).thenReturn(false);
        AppOrderParam param = order("takein", "1");
        param.setCouponId("9");

        assertThrows(ServiceException.class, () -> service.createOrder(7L, param));

        verify(coupons).update(any(Wrapper.class));
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void decrementFailsClosedWhenItsLockIsUnavailable() {
        when(lock.tryLock()).thenReturn(false);

        assertThrows(ServiceException.class,
                () -> service.deStockIncSale(List.of("1"), List.of("1"), List.of("size")));

        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void createClampsCouponOverageToZeroAndDoesNotChargeDineInPostage() {
        when(lock.tryLock()).thenReturn(true);
        StoreShopDO shop = activeShop();
        shop.setDeliveryPrice(new BigDecimal("4.00"));
        when(shops.getById(12L)).thenReturn(shop);
        StoreProductDO product = product(12);
        when(products.getById(1L)).thenReturn(product);
        when(products.getById("1")).thenReturn(product);
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku());
        CouponUserDO coupon = validCoupon();
        coupon.setValue(new BigDecimal("5.00"));
        when(coupons.getById(9)).thenReturn(coupon);
        when(coupons.update(any(Wrapper.class))).thenReturn(true);
        AppOrderParam param = order("takein", "1");
        param.setCouponId("9");

        service.createOrder(7L, param);

        ArgumentCaptor<StoreOrderDO> order = ArgumentCaptor.forClass(StoreOrderDO.class);
        verify(storeOrders).insert(order.capture());
        assertEquals(0, order.getValue().getPayPrice().compareTo(BigDecimal.ZERO));
        assertEquals(0, order.getValue().getTotalPostage().compareTo(BigDecimal.ZERO));
        assertEquals(0, order.getValue().getPayPostage().compareTo(BigDecimal.ZERO));
        verify(products).decProductStock(1, 1L, "size", 0L, "");
    }

    private static AppOrderParam order(String type, String quantity) {
        AppOrderParam param = new AppOrderParam();
        param.setShopId("12");
        param.setOrderType(type);
        param.setGettime(0);
        param.setProductId(List.of("1"));
        param.setNumber(List.of(quantity));
        param.setSpec(List.of("size"));
        return param;
    }

    private static StoreShopDO activeShop() {
        StoreShopDO shop = new StoreShopDO();
        shop.setId(12L);
        shop.setStatus(ShopCommonEnum.IS_STATUS_1.getValue());
        shop.setDeliveryPrice(BigDecimal.ZERO);
        return shop;
    }

    private static StoreProductDO product(int shopId) {
        StoreProductDO product = new StoreProductDO();
        product.setId(1L);
        product.setShopId(shopId);
        product.setIsShow(ShopCommonEnum.SHOW_1.getValue());
        product.setGiveIntegral(BigDecimal.ZERO);
        return product;
    }

    private static StoreProductAttrValueDO sku() {
        StoreProductAttrValueDO sku = new StoreProductAttrValueDO();
        sku.setProductId(1L);
        sku.setSku("size");
        sku.setPrice(new BigDecimal("2.00"));
        return sku;
    }

    private static CouponUserDO validCoupon() {
        CouponUserDO coupon = new CouponUserDO();
        coupon.setId(9);
        coupon.setUserId(7);
        coupon.setStatus(ShopCommonEnum.IS_STATUS_0.getValue());
        coupon.setShopId("12");
        coupon.setType(1);
        coupon.setLeast(BigDecimal.ZERO);
        coupon.setValue(new BigDecimal("1.00"));
        coupon.setStartTime(LocalDateTime.now().minusDays(1));
        coupon.setEndTime(LocalDateTime.now().plusDays(1));
        return coupon;
    }
}
