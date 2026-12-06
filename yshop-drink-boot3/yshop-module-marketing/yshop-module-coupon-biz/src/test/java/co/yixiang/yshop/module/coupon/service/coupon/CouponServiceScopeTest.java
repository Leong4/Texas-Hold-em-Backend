package co.yixiang.yshop.module.coupon.service.coupon;

import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponCreateReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponPageReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.coupon.vo.CouponUpdateReqVO;
import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import co.yixiang.yshop.module.coupon.service.scope.CouponShopScope;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.dal.mysql.storeshop.StoreShopMapper;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CouponServiceScopeTest {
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

    @Test void createBindsActualStoreAndResetsClientSuppliedReceiveCounter() {
        CouponCreateReqVO req = createReq(); req.setReceive(44); req.setShopName("forged");
        service.create(req);
        var capture = org.mockito.ArgumentCaptor.forClass(CouponDO.class);
        verify(couponMapper).insert(capture.capture());
        assertEquals("2", capture.getValue().getShopId());
        assertEquals("River Shop", capture.getValue().getShopName());
        assertEquals(0, capture.getValue().getReceive());
    }

    @Test void createAllowsOnlyNullOrZeroScoreAndRejectsNonzeroValues() {
        for (Integer score : new Integer[]{1, -1}) {
            CouponCreateReqVO req = createReq(); req.setScore(score);
            assertThrows(RuntimeException.class, () -> service.create(req));
        }
        verify(couponMapper, never()).insert(any(CouponDO.class));

        CouponCreateReqVO zero = createReq(); zero.setScore(0);
        service.create(zero);
        CouponCreateReqVO unconfiguredLegacyFree = createReq(); unconfiguredLegacyFree.setScore(null);
        service.create(unconfiguredLegacyFree);
        verify(couponMapper, times(2)).insert(any(CouponDO.class));
    }

    @Test void updateLocksExistingTemplateAndPreservesStoreAndConsumedCount() {
        CouponDO existing = new CouponDO(); existing.setId(8L); existing.setShopId("2");
        existing.setShopName("old name"); existing.setReceive(4); existing.setDistribute(10); existing.setType(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(existing);
        when(couponMapper.updateById(any(CouponDO.class))).thenReturn(1);
        CouponUpdateReqVO req = updateReq(); req.setReceive(1);

        service.update(req);

        var capture = org.mockito.ArgumentCaptor.forClass(CouponDO.class);
        verify(couponMapper).updateById(capture.capture());
        assertEquals("2", capture.getValue().getShopId());
        assertEquals("River Shop", capture.getValue().getShopName());
        assertEquals(4, capture.getValue().getReceive());
        verify(couponMapper).selectByIdForUpdate(8L);
    }

    @Test void updateCannotMoveTemplateOrReduceDistributionBelowReceived() {
        CouponDO existing = new CouponDO(); existing.setId(8L); existing.setShopId("2");
        existing.setReceive(5); existing.setDistribute(10);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(existing);
        CouponUpdateReqVO moved = updateReq(); moved.setShopId("3");
        assertThrows(RuntimeException.class, () -> service.update(moved));
        CouponUpdateReqVO reduced = updateReq(); reduced.setDistribute(4);
        assertThrows(RuntimeException.class, () -> service.update(reduced));
        verify(couponMapper, never()).updateById(any(CouponDO.class));
    }

    @Test void positiveScoreTemplateIsPreservedButCannotBeEditedOrReenabled() {
        CouponDO existing = new CouponDO(); existing.setId(8L); existing.setShopId("2");
        existing.setReceive(0); existing.setDistribute(10); existing.setType(0); existing.setScore(7);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(existing);

        CouponUpdateReqVO unchanged = updateReq(); unchanged.setScore(7);
        assertThrows(RuntimeException.class, () -> service.update(unchanged));
        CouponUpdateReqVO cleared = updateReq(); cleared.setScore(0);
        assertThrows(RuntimeException.class, () -> service.update(cleared));
        verify(couponMapper, never()).updateById(any(CouponDO.class));
        assertEquals(7, existing.getScore());

        CouponDO freeTemplate = new CouponDO(); freeTemplate.setId(8L); freeTemplate.setShopId("2");
        freeTemplate.setReceive(0); freeTemplate.setDistribute(10); freeTemplate.setType(0); freeTemplate.setScore(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(freeTemplate);
        CouponUpdateReqVO enablePoints = updateReq(); enablePoints.setScore(3);
        assertThrows(RuntimeException.class, () -> service.update(enablePoints));
        verify(couponMapper, never()).updateById(any(CouponDO.class));
    }

    @Test void positiveScoreTemplateCannotBeDeletedAsPartOfTheDisabledFeature() {
        CouponDO existing = new CouponDO(); existing.setId(8L); existing.setShopId("2");
        existing.setReceive(0); existing.setType(0); existing.setScore(5);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(existing);

        assertThrows(RuntimeException.class, () -> service.delete(8L));

        assertEquals(5, existing.getScore());
        verify(couponMapper, never()).deleteById(anyLong());
    }

    @Test void createAndUpdateRejectTakeoutOrInvalidSwitchAndLegacyTakeoutStaysReadOnly() {
        CouponCreateReqVO takeout = createReq(); takeout.setType(2);
        assertThrows(RuntimeException.class, () -> service.create(takeout));
        CouponCreateReqVO invalidSwitch = createReq(); invalidSwitch.setIsSwitch(2);
        assertThrows(RuntimeException.class, () -> service.create(invalidSwitch));
        verify(couponMapper, never()).insert(any(CouponDO.class));

        CouponDO existing = new CouponDO(); existing.setId(8L); existing.setShopId("2");
        existing.setReceive(0); existing.setDistribute(10); existing.setType(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(existing);
        CouponUpdateReqVO updateTakeout = updateReq(); updateTakeout.setType(2);
        assertThrows(RuntimeException.class, () -> service.update(updateTakeout));
        CouponUpdateReqVO updateInvalidSwitch = updateReq(); updateInvalidSwitch.setIsSwitch(-1);
        assertThrows(RuntimeException.class, () -> service.update(updateInvalidSwitch));

        existing.setType(2);
        when(couponMapper.selectById(8L)).thenReturn(existing);
        when(shopScope.templateAppliesTo("2", 2L, true)).thenReturn(true);
        assertEquals(2, service.get(8L).getType());
        assertThrows(RuntimeException.class, () -> service.update(updateReq()));
        assertThrows(RuntimeException.class, () -> service.delete(8L));
        verify(couponMapper, never()).updateById(any(CouponDO.class));
        verify(couponMapper, never()).deleteById(anyLong());
    }

    @Test void deleteOnlyRemovesAnUnusedTemplateInTheAuthorizedStore() {
        CouponDO existing = new CouponDO(); existing.setId(8L); existing.setShopId("2");
        existing.setReceive(0); existing.setType(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(existing);
        when(couponMapper.deleteById(8L)).thenReturn(1);
        when(shopScope.parseDedicatedShopId("0")).thenThrow(new RuntimeException("forbidden"));
        service.delete(8L);
        verify(couponMapper).deleteById(8L);

        existing.setShopId("0");
        assertThrows(RuntimeException.class, () -> service.delete(8L));
        verify(couponMapper, times(1)).deleteById(8L);
    }

    @Test void pageAndDetailAreBoundToStoreAndCommonTemplatesOnly() {
        when(shopScope.templateAppliesTo("3", 2L, true)).thenReturn(false);
        var foreign = new CouponDO(); foreign.setId(9L); foreign.setShopId("3");
        when(couponMapper.selectById(9L)).thenReturn(foreign);
        assertThrows(RuntimeException.class, () -> service.get(9L));

        var req = new CouponPageReqVO(); req.setShopId("3");
        assertThrows(RuntimeException.class, () -> service.getPage(req));
        verify(couponMapper, never()).selectPage(any(CouponPageReqVO.class), any(Wrapper.class));

        var page = new CouponPageReqVO();
        service.getPage(page);
        var capture = org.mockito.ArgumentCaptor.forClass(AbstractWrapper.class);
        verify(couponMapper).selectPage(eq(page), capture.capture());
        String sql = capture.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("shop_id"));
        assertTrue(capture.getValue().getParamNameValuePairs().containsValue("2"));
        assertTrue(capture.getValue().getParamNameValuePairs().containsValue("0"));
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
