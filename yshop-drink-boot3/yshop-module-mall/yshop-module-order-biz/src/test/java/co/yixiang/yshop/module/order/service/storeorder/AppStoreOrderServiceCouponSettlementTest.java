package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import co.yixiang.yshop.module.coupon.service.couponuser.AppCouponUserService;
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

import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.COUPON_NOT_CONDITION;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.COUPON_SCOPE_NOT_MATCH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 券结算（下单链路）单测（L3 资金级）：半价、范围命中/未命中、封顶、一单一张券互斥与满减回归。
 *
 * @author yshop
 */
class AppStoreOrderServiceCouponSettlementTest {

    private AppStoreOrderServiceImpl service;
    private AppStoreShopService shops;
    private AppStoreProductService products;
    private StoreProductAttrValueService skuValues;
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
    void halfPriceWholeOrderCouponDiscountsToFloorCentAndRecordsDiscountType() {
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(products.getById("1")).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku("105.01"));
        CouponUserDO coupon = discountCoupon(50, 0, null, null);
        when(coupons.getById(9)).thenReturn(coupon);
        when(coupons.update(any(Wrapper.class))).thenReturn(true);
        AppOrderParam param = order("takein", "1");
        param.setCouponId("9");

        service.createOrder(7L, param);

        ArgumentCaptor<StoreOrderDO> saved = ArgumentCaptor.forClass(StoreOrderDO.class);
        verify(storeOrders).insert(saved.capture());
        // 105.01 元半价优惠=10501×50/100 向下取整=5250 分=52.50 元；应付=105.01−52.50=52.51 元
        assertEquals(0, new BigDecimal("52.50").compareTo(saved.getValue().getCouponPrice()));
        assertEquals(Integer.valueOf(CouponSettlementPolicy.DISCOUNT_TYPE_DISCOUNT), saved.getValue().getDiscountType());
        assertEquals(0, new BigDecimal("105.01").compareTo(saved.getValue().getTotalPrice()));
        assertEquals(0, new BigDecimal("52.51").compareTo(saved.getValue().getPayPrice()));
    }

    @Test
    void halfPriceWholeOrderOddAmountFloorsToCent() {
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(products.getById("1")).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku("33.33"));
        CouponUserDO coupon = discountCoupon(50, 0, null, null);
        when(coupons.getById(9)).thenReturn(coupon);
        when(coupons.update(any(Wrapper.class))).thenReturn(true);
        AppOrderParam param = order("takein", "1");
        param.setCouponId("9");

        service.createOrder(7L, param);

        ArgumentCaptor<StoreOrderDO> saved = ArgumentCaptor.forClass(StoreOrderDO.class);
        verify(storeOrders).insert(saved.capture());
        // 3333×50/100=1666.5 → 1666 分=16.66 元
        assertEquals(0, new BigDecimal("16.66").compareTo(saved.getValue().getCouponPrice()));
        assertEquals(0, new BigDecimal("16.67").compareTo(saved.getValue().getPayPrice()));
    }

    @Test
    void scopeCouponRejectsOrderWithoutMatchedProductAndKeepsCouponUnclaimed() {
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(products.getById("1")).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku("10.00"));
        CouponUserDO coupon = discountCoupon(50, 0,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(5L));
        when(coupons.getById(9)).thenReturn(coupon);
        AppOrderParam param = order("takein", "1");
        param.setCouponId("9");

        ServiceException ex = assertThrows(ServiceException.class, () -> service.createOrder(7L, param));

        assertEquals(COUPON_SCOPE_NOT_MATCH.getCode(), ex.getCode());
        verify(coupons, never()).update(any(Wrapper.class));
        verify(storeOrders, never()).insert(any(StoreOrderDO.class));
        verify(products, never()).decProductStock(anyInt(), any(), any(), any(), any());
    }

    @Test
    void scopeAndCapComboDiscountsOnlyMatchedLineUpToCap() {
        when(lock.tryLock()).thenReturn(true);
        StoreProductDO productOne = product(12);
        StoreProductDO productTwo = product(12);
        productTwo.setId(2L);
        when(products.getById(1L)).thenReturn(productOne);
        when(products.getById(2L)).thenReturn(productTwo);
        when(products.getById("1")).thenReturn(productOne);
        when(products.getById("2")).thenReturn(productTwo);
        StoreProductAttrValueDO skuOne = sku("99.99");
        StoreProductAttrValueDO skuTwo = sku("10.00");
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(skuOne, skuTwo);
        // 商品1命中(30%折,优惠7000分>封顶5000)，商品2不命中
        CouponUserDO coupon = discountCoupon(30, 5000,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(1L));
        when(coupons.getById(9)).thenReturn(coupon);
        when(coupons.update(any(Wrapper.class))).thenReturn(true);
        AppOrderParam param = order("takein", "1", "1");
        param.setCouponId("9");

        service.createOrder(7L, param);

        ArgumentCaptor<StoreOrderDO> saved = ArgumentCaptor.forClass(StoreOrderDO.class);
        verify(storeOrders).insert(saved.capture());
        // 命中行优惠 9999−floor(9999×30/100)=7000 → 封顶 5000 分=50.00 元；应付=109.99−50.00=59.99 元
        assertEquals(0, new BigDecimal("50.00").compareTo(saved.getValue().getCouponPrice()));
        assertEquals(0, new BigDecimal("59.99").compareTo(saved.getValue().getPayPrice()));
        assertEquals(Integer.valueOf(CouponSettlementPolicy.DISCOUNT_TYPE_DISCOUNT), saved.getValue().getDiscountType());
    }

    @Test
    void oneCouponPerOrderIsEnforcedAcrossSequentialOrders() {
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(products.getById("1")).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku("105.01"));
        CouponUserDO unclaimed = discountCoupon(50, 0, null, null);
        CouponUserDO claimed = discountCoupon(50, 0, null, null);
        claimed.setStatus(ShopCommonEnum.IS_STATUS_1.getValue());
        // 第一次下单领到可用券，第二次下单时该券已被核销（status=1）。
        when(coupons.getById(9)).thenReturn(unclaimed, claimed);
        when(coupons.update(any(Wrapper.class))).thenReturn(true);
        AppOrderParam param = order("takein", "1");
        param.setCouponId("9");

        service.createOrder(7L, param);

        ServiceException ex = assertThrows(ServiceException.class, () -> service.createOrder(7L, param));
        assertEquals(COUPON_NOT_CONDITION.getCode(), ex.getCode());
        // 一单一张券：核销动作只在第一单发生，第二单未再核销。
        verify(coupons, times(1)).update(any(Wrapper.class));
        verify(storeOrders, times(1)).insert(any(StoreOrderDO.class));
    }

    @Test
    void legacyReductionCouponKeepsValueBehaviorAndRecordsTypeZero() {
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(products.getById("1")).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku("2.00"));
        CouponUserDO coupon = validCoupon();
        when(coupons.getById(9)).thenReturn(coupon);
        when(coupons.update(any(Wrapper.class))).thenReturn(true);
        AppOrderParam param = order("takein", "1");
        param.setCouponId("9");

        service.createOrder(7L, param);

        ArgumentCaptor<StoreOrderDO> saved = ArgumentCaptor.forClass(StoreOrderDO.class);
        verify(storeOrders).insert(saved.capture());
        // 满减回归：优惠=券面值1.00 元，优惠方式记录为满减0。
        assertEquals(0, new BigDecimal("1.00").compareTo(saved.getValue().getCouponPrice()));
        assertEquals(Integer.valueOf(CouponSettlementPolicy.DISCOUNT_TYPE_REDUCTION), saved.getValue().getDiscountType());
        assertEquals(0, new BigDecimal("1.00").compareTo(saved.getValue().getPayPrice()));
    }

    @Test
    void orderWithoutCouponLeavesDiscountTypeNull() {
        when(lock.tryLock()).thenReturn(true);
        when(products.getById(1L)).thenReturn(product(12));
        when(products.getById("1")).thenReturn(product(12));
        when(skuValues.getOne(any(Wrapper.class))).thenReturn(sku("2.00"));
        AppOrderParam param = order("takein", "1");

        service.createOrder(7L, param);

        ArgumentCaptor<StoreOrderDO> saved = ArgumentCaptor.forClass(StoreOrderDO.class);
        verify(storeOrders).insert(saved.capture());
        assertNull(saved.getValue().getDiscountType());
        assertEquals(0, BigDecimal.ZERO.compareTo(saved.getValue().getCouponPrice()));
        verify(coupons, never()).getById(any());
    }

    private static AppOrderParam order(String type, String... quantities) {
        AppOrderParam param = new AppOrderParam();
        param.setShopId("12");
        param.setOrderType(type);
        param.setGettime(0);
        if (quantities.length == 1) {
            param.setProductId(List.of("1"));
            param.setNumber(List.of(quantities[0]));
        } else {
            param.setProductId(List.of("1", "2"));
            param.setNumber(List.of(quantities[0], quantities[1]));
        }
        param.setSpec(quantities.length == 1 ? List.of("size") : List.of("size", "size"));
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

    private static StoreProductAttrValueDO sku(String price) {
        StoreProductAttrValueDO sku = new StoreProductAttrValueDO();
        sku.setProductId(1L);
        sku.setSku("size");
        sku.setPrice(new BigDecimal(price));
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

    private static CouponUserDO discountCoupon(Integer percent, Integer maxDiscountFen,
                                               Integer scopeType, List<Long> scopeProductIds) {
        CouponUserDO coupon = validCoupon();
        coupon.setValue(BigDecimal.ZERO);
        coupon.setDiscountType(CouponSettlementPolicy.DISCOUNT_TYPE_DISCOUNT);
        coupon.setDiscountPercent(percent);
        coupon.setMaxDiscountFen(maxDiscountFen);
        coupon.setScopeType(scopeType);
        coupon.setScopeProductIds(scopeProductIds);
        return coupon;
    }

}
