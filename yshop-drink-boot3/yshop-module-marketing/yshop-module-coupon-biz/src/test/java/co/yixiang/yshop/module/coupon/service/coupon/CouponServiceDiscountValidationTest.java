package co.yixiang.yshop.module.coupon.service.coupon;

import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponCreateReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponUpdateReqVO;
import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import co.yixiang.yshop.module.coupon.service.scope.CouponShopScope;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.dal.mysql.storeshop.StoreShopMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理端券模板折扣/范围字段校验单测：折扣券必填1-99折扣率、指定商品1-50个、封顶>=0、满减券忽略折扣字段。
 *
 * @author yshop
 */
class CouponServiceDiscountValidationTest {

    private final CouponMapper couponMapper = mock(CouponMapper.class);
    private final StoreShopMapper storeShopMapper = mock(StoreShopMapper.class);
    private final CouponShopScope shopScope = mock(CouponShopScope.class);
    private final CouponServiceImpl service = new CouponServiceImpl();

    @BeforeEach void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CouponDO.class);
        ReflectionTestUtils.setField(service, "Mapper", couponMapper);
        ReflectionTestUtils.setField(service, "storeShopMapper", storeShopMapper);
        ReflectionTestUtils.setField(service, "shopScope", shopScope);
        when(shopScope.parseDedicatedShopId("2")).thenReturn(2L);
        when(shopScope.requireAuthorizedMallShop(2L)).thenReturn(2L);
        when(shopScope.requireSoleAuthorizedMallShop()).thenReturn(2L);
        var shop = new StoreShopDO(); shop.setId(2L); shop.setName("River Shop");
        when(storeShopMapper.selectById(2L)).thenReturn(shop);
    }

    @Test void createStoresNormalizedDiscountFieldsForDiscountTemplate() {
        CouponCreateReqVO req = createReq();
        req.setDiscountType(1); req.setDiscountPercent(50); req.setMaxDiscountFen(1000);
        req.setScopeType(1); req.setScopeProductIds(List.of(3L, 7L));

        service.create(req);

        var capture = ArgumentCaptor.forClass(CouponDO.class);
        verify(couponMapper).insert(capture.capture());
        CouponDO saved = capture.getValue();
        assertEquals(1, saved.getDiscountType());
        assertEquals(50, saved.getDiscountPercent());
        assertEquals(1000, saved.getMaxDiscountFen());
        assertEquals(1, saved.getScopeType());
        assertEquals(List.of(3L, 7L), saved.getScopeProductIds());
    }

    @Test void createRejectsInvalidDiscountPercent() {
        for (Integer percent : new Integer[]{null, 0, 100, -1, 101}) {
            CouponCreateReqVO req = createReq();
            req.setDiscountType(1); req.setDiscountPercent(percent); req.setScopeType(0);
            assertThrows(RuntimeException.class, () -> service.create(req));
        }
        // 合法边界：1 与 99
        CouponCreateReqVO floor = createReq();
        floor.setDiscountType(1); floor.setDiscountPercent(1); floor.setScopeType(0);
        service.create(floor);
        CouponCreateReqVO ceil = createReq();
        ceil.setDiscountType(1); ceil.setDiscountPercent(99); ceil.setScopeType(0);
        service.create(ceil);
        verify(couponMapper, times(2)).insert(any(CouponDO.class));
    }

    @Test void createRejectsInvalidScopeProductIdsWhenScopeSpecified() {
        // 空数组/缺失/超过50个/重复/非正数均拒绝
        CouponCreateReqVO missing = createReq();
        missing.setDiscountType(1); missing.setDiscountPercent(50);
        missing.setScopeType(1); missing.setScopeProductIds(null);
        assertThrows(RuntimeException.class, () -> service.create(missing));

        CouponCreateReqVO empty = createReq();
        empty.setDiscountType(1); empty.setDiscountPercent(50);
        empty.setScopeType(1); empty.setScopeProductIds(List.of());
        assertThrows(RuntimeException.class, () -> service.create(empty));

        CouponCreateReqVO tooMany = createReq();
        tooMany.setDiscountType(1); tooMany.setDiscountPercent(50);
        tooMany.setScopeType(1); tooMany.setScopeProductIds(LongStream.rangeClosed(1, 51).boxed().toList());
        assertThrows(RuntimeException.class, () -> service.create(tooMany));

        CouponCreateReqVO duplicated = createReq();
        duplicated.setDiscountType(1); duplicated.setDiscountPercent(50);
        duplicated.setScopeType(1); duplicated.setScopeProductIds(List.of(3L, 3L));
        assertThrows(RuntimeException.class, () -> service.create(duplicated));

        CouponCreateReqVO nonPositive = createReq();
        nonPositive.setDiscountType(1); nonPositive.setDiscountPercent(50);
        nonPositive.setScopeType(1); nonPositive.setScopeProductIds(List.of(3L, 0L));
        assertThrows(RuntimeException.class, () -> service.create(nonPositive));
        verify(couponMapper, never()).insert(any(CouponDO.class));

        // 恰好50个通过
        CouponCreateReqVO max = createReq();
        max.setDiscountType(1); max.setDiscountPercent(50);
        max.setScopeType(1); max.setScopeProductIds(LongStream.rangeClosed(1, 50).boxed().toList());
        service.create(max);
        verify(couponMapper).insert(any(CouponDO.class));
    }

    @Test void createWholeOrderScopeDropsScopeProductIds() {
        CouponCreateReqVO req = createReq();
        req.setDiscountType(1); req.setDiscountPercent(50);
        req.setScopeType(0); req.setScopeProductIds(List.of(3L));

        service.create(req);

        var capture = ArgumentCaptor.forClass(CouponDO.class);
        verify(couponMapper).insert(capture.capture());
        assertEquals(0, capture.getValue().getScopeType());
        assertNull(capture.getValue().getScopeProductIds());
    }

    @Test void createRejectsNegativeMaxDiscountFenAndDefaultsMissingFields() {
        CouponCreateReqVO negative = createReq();
        negative.setDiscountType(1); negative.setDiscountPercent(50);
        negative.setMaxDiscountFen(-1); negative.setScopeType(0);
        assertThrows(RuntimeException.class, () -> service.create(negative));
        verify(couponMapper, never()).insert(any(CouponDO.class));

        // 缺省封顶=0（不封顶）
        CouponCreateReqVO unconfigured = createReq();
        unconfigured.setDiscountType(1); unconfigured.setDiscountPercent(50); unconfigured.setScopeType(0);
        service.create(unconfigured);
        var capture = ArgumentCaptor.forClass(CouponDO.class);
        verify(couponMapper).insert(capture.capture());
        assertEquals(0, capture.getValue().getMaxDiscountFen());
    }

    @Test void createLegacyFormDefaultsToReductionWholeOrderAndIgnoresDiscountFields() {
        // 旧表单：不传折扣字段 → 满减+整单；折扣率字段被忽略归零。
        CouponCreateReqVO req = createReq();
        req.setDiscountPercent(50); req.setMaxDiscountFen(500);
        req.setScopeType(null); req.setScopeProductIds(List.of(3L));

        service.create(req);

        var capture = ArgumentCaptor.forClass(CouponDO.class);
        verify(couponMapper).insert(capture.capture());
        CouponDO saved = capture.getValue();
        assertEquals(0, saved.getDiscountType());
        assertEquals(0, saved.getDiscountPercent());
        assertEquals(500, saved.getMaxDiscountFen());
        assertEquals(0, saved.getScopeType());
        assertNull(saved.getScopeProductIds());
    }

    @Test void createRejectsUnknownDiscountTypeOrScopeType() {
        CouponCreateReqVO badType = createReq();
        badType.setDiscountType(2); badType.setScopeType(0);
        assertThrows(RuntimeException.class, () -> service.create(badType));
        CouponCreateReqVO badScope = createReq();
        badScope.setDiscountType(1); badScope.setDiscountPercent(50); badScope.setScopeType(2);
        assertThrows(RuntimeException.class, () -> service.create(badScope));
        verify(couponMapper, never()).insert(any(CouponDO.class));
    }

    @Test void updateNormalizesDiscountFieldsWithExistingTemplateLocks() {
        CouponDO existing = new CouponDO(); existing.setId(8L); existing.setShopId("2");
        existing.setReceive(4); existing.setDistribute(10); existing.setType(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(existing);
        when(couponMapper.updateById(any(CouponDO.class))).thenReturn(1);
        CouponUpdateReqVO req = updateReq();
        req.setDiscountType(1); req.setDiscountPercent(50); req.setMaxDiscountFen(1000);
        req.setScopeType(1); req.setScopeProductIds(List.of(3L, 7L));

        service.update(req);

        var capture = ArgumentCaptor.forClass(CouponDO.class);
        verify(couponMapper).updateById(capture.capture());
        CouponDO saved = capture.getValue();
        assertEquals(1, saved.getDiscountType());
        assertEquals(50, saved.getDiscountPercent());
        assertEquals(1000, saved.getMaxDiscountFen());
        assertEquals(1, saved.getScopeType());
        assertEquals(List.of(3L, 7L), saved.getScopeProductIds());
        assertEquals(4, saved.getReceive());
    }

    private static CouponCreateReqVO createReq() {
        var req = new CouponCreateReqVO(); req.setShopId("2"); req.setTitle("Offer");
        req.setLeast(new BigDecimal("10")); req.setValue(new BigDecimal("5"));
        req.setStartTime(LocalDateTime.now().plusMinutes(1)); req.setEndTime(LocalDateTime.now().plusDays(2));
        req.setDistribute(20); req.setLimit(0); req.setIsSwitch(1); req.setType(0); return req;
    }

    private static CouponUpdateReqVO updateReq() {
        var req = new CouponUpdateReqVO(); req.setId(8L); req.setShopId("2"); req.setTitle("Offer");
        req.setLeast(new BigDecimal("10")); req.setValue(new BigDecimal("5"));
        req.setStartTime(LocalDateTime.now().plusMinutes(1)); req.setEndTime(LocalDateTime.now().plusDays(2));
        req.setDistribute(20); req.setLimit(0); req.setIsSwitch(1); req.setType(0); return req;
    }
}
