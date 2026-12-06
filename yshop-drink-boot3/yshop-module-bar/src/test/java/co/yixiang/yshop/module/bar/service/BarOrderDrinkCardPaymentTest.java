package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.bar.dal.mysql.BarShopMapper;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;

class BarOrderDrinkCardPaymentTest {

    @Test
    void mapsOnlyOneActiveShopAndRequiresFrozenMappingAtDebit() {
        BarShopMapper shops = mock(BarShopMapper.class);
        BarAssetService assets = mock(BarAssetService.class);
        MemberUserApi members = mock(MemberUserApi.class);
        BarOrderDrinkCardPayment payment = payment(shops, assets, members);
        when(members.getUser(91L)).thenReturn(member(91L, 0));
        when(shops.activeList()).thenReturn(List.of(Map.of("id", 1001L, "mallShopId", 2L)));
        when(shops.lockActive(1001L)).thenReturn(1001L);
        when(assets.consumeDrinkCardOnce(1001L, 91L, 3L, "1234567890123456789"))
                .thenReturn(17L);

        assertEquals(1001L, payment.resolveBarShopId(2L, 91L));
        assertEquals(17L, payment.consume(2L, 1001L, 91L, 3L, "1234567890123456789"));
        assertThrows(ServiceException.class,
                () -> payment.consume(2L, 1002L, 91L, 3L, "1234567890123456789"));
        verify(assets).consumeDrinkCardOnce(1001L, 91L, 3L, "1234567890123456789");
        verify(assets, never()).consumeDrinkCardOnce(1002L, 91L, 3L, "1234567890123456789");
        inOrder(shops).verify(shops).lockActive(1001L);
    }

    @Test
    void rejectsMissingAndAmbiguousActiveMappings() {
        BarShopMapper shops = mock(BarShopMapper.class);
        BarAssetService assets = mock(BarAssetService.class);
        MemberUserApi members = mock(MemberUserApi.class);
        BarOrderDrinkCardPayment payment = payment(shops, assets, members);
        when(members.getUser(91L)).thenReturn(member(91L, 0));

        when(shops.activeList()).thenReturn(List.of());
        assertThrows(ServiceException.class, () -> payment.resolveBarShopId(2L, 91L));
        when(shops.activeList()).thenReturn(List.of(
                Map.of("id", 1001L, "mallShopId", 2L),
                Map.of("id", 1002L, "mallShopId", 2L)));
        assertThrows(ServiceException.class, () -> payment.resolveBarShopId(2L, 91L));
    }

    @Test
    void rechecksMappingAfterLockingCandidateAndFailsClosedOnConcurrentRemap() {
        BarShopMapper shops = mock(BarShopMapper.class);
        BarAssetService assets = mock(BarAssetService.class);
        MemberUserApi members = mock(MemberUserApi.class);
        BarOrderDrinkCardPayment payment = payment(shops, assets, members);
        when(members.getUser(91L)).thenReturn(member(91L, 0));
        when(shops.activeList()).thenReturn(
                List.of(Map.of("id", 1001L, "mallShopId", 2L)),
                List.of(Map.of("id", 1002L, "mallShopId", 2L)));
        when(shops.lockActive(1001L)).thenReturn(1001L);

        assertThrows(ServiceException.class, () -> payment.resolveBarShopId(2L, 91L));
        verify(assets, never()).consumeDrinkCardOnce(1001L, 91L, 3L, "1234567890123456789");
    }

    @Test
    void rejectsMissingOrInactiveMemberBeforeResolvingCardShop() {
        BarShopMapper shops = mock(BarShopMapper.class);
        BarAssetService assets = mock(BarAssetService.class);
        MemberUserApi members = mock(MemberUserApi.class);
        BarOrderDrinkCardPayment payment = payment(shops, assets, members);
        when(members.getUser(91L)).thenReturn(null, member(91L, 1));

        assertThrows(ServiceException.class, () -> payment.resolveBarShopId(2L, 91L));
        assertThrows(ServiceException.class, () -> payment.resolveBarShopId(2L, 91L));

        verify(shops, never()).activeList();
        verify(assets, never()).consumeDrinkCardOnce(anyLong(), anyLong(), anyLong(), anyString());
    }

    @Test
    void resolvesZeroPriceCardOrderForAnActiveMemberWithoutDebit() {
        BarShopMapper shops = mock(BarShopMapper.class);
        BarAssetService assets = mock(BarAssetService.class);
        MemberUserApi members = mock(MemberUserApi.class);
        BarOrderDrinkCardPayment payment = payment(shops, assets, members);
        when(members.getUser(91L)).thenReturn(member(91L, 0));
        when(shops.activeList()).thenReturn(
                List.of(Map.of("id", 1001L, "mallShopId", 2L)),
                List.of(Map.of("id", 1001L, "mallShopId", 2L)));
        when(shops.lockActive(1001L)).thenReturn(1001L);

        assertEquals(1001L, payment.resolveBarShopId(2L, 91L));

        verify(members).getUser(91L);
        verify(assets, never()).consumeDrinkCardOnce(anyLong(), anyLong(), anyLong(), anyString());
    }

    private static BarOrderDrinkCardPayment payment(BarShopMapper shops, BarAssetService assets,
                                                     MemberUserApi members) {
        return new BarOrderDrinkCardPayment(shops, assets, new BarShopService(shops, members));
    }

    private static MemberUserRespDTO member(Long userId, int status) {
        MemberUserRespDTO member = new MemberUserRespDTO();
        member.setId(userId);
        member.setStatus(status);
        return member;
    }
}
