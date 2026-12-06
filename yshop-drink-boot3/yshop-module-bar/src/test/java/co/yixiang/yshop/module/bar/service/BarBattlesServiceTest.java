package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTableDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarSeatMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTableMapper;
import co.yixiang.yshop.module.bar.service.engine.BarQrToken;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDateTime;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.QR_TOKEN_INVALID;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SEAT_ALREADY_OCCUPIED;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SEAT_FULL;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SEAT_NOT_FOUND;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SHOP_NOT_FOUND;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.TABLE_SEAT_RANGE_INVALID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BarBattlesServiceTest extends co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest {

    private final BarTableMapper tableMapper = mock(BarTableMapper.class);
    private final BarSeatMapper seatMapper = mock(BarSeatMapper.class);
    private final BarShopService shopService = mock(BarShopService.class);
    private final MemberUserApi memberUserApi = mock(MemberUserApi.class);
    private final co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper tournamentMapper = mock(co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper.class);
    private final BarBattlesService service = new BarBattlesService(tableMapper, seatMapper, tournamentMapper, shopService, memberUserApi);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "qrSecret", "unit-secret");
        // These scenarios explicitly test the legacy opt-out; production defaults to ticket-required.
        ReflectionTestUtils.setField(service, "requireTicket", false);
        MemberUserRespDTO member = new MemberUserRespDTO();
        member.setId(90001L);
        member.setNickname("玩家");
        member.setStatus(0);
        when(memberUserApi.getUser(90001L)).thenReturn(member);
    }

    @Test
    void ticketRequiredClosesLegacyBypassBeforeAnySeatWrite() {
        ReflectionTestUtils.setField(service, "requireTicket", true);
        assertServiceException(() -> service.scanJoin(1001L, 90001L,
                BarQrToken.sign("unit-secret", 2L, 600, Instant.now())),
                co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.TICKET_REQUIRED);
        verifyNoInteractions(tableMapper, seatMapper);
    }

    @Test
    void repeatedScanAtSameTableReturnsExistingSeat() {
        BarTableDO table = table(2L, 1001L);
        BarSeatDO occupied = seat(20L, 2L, 3, 90001L);
        occupied.setSeatTime(LocalDateTime.of(2026, 10, 13, 18, 0));
        when(tableMapper.selectById(2L)).thenReturn(table);
        when(seatMapper.selectOne(any())).thenReturn(occupied);

        BarBattlesService.SeatVO result = service.scanJoin(1001L, 90001L,
                BarQrToken.sign("unit-secret", 2L, 600, Instant.now()));

        assertEquals(3, result.seatNo());
        assertEquals(occupied.getSeatTime(), result.seatTime());
        verify(seatMapper, never()).selectList(any());
        verify(seatMapper, never()).update(any(), any());
    }

    @Test
    void scanJoinDoesNotExposeOrClaimHistoricalSeatsAboveNine() {
        when(tableMapper.selectById(2L)).thenReturn(table(2L, 1001L));
        when(seatMapper.selectCount(any())).thenReturn(1L);
        assertServiceException(() -> service.scanJoin(1001L, 90001L,
                BarQrToken.sign("unit-secret", 2L, 600, Instant.now())), TABLE_SEAT_RANGE_INVALID);
        verify(seatMapper, never()).selectOne(any());
        verify(seatMapper, never()).selectList(any());
        verify(seatMapper, never()).update(any(), any());

        reset(seatMapper);
        when(tableMapper.selectById(2L)).thenReturn(table(2L, 1001L));
        when(seatMapper.selectOne(any())).thenReturn(null);
        BarSeatDO legacyFreeSeat = seat(21L, 2L, 10, null);
        legacyFreeSeat.setStatus(0);
        when(seatMapper.selectList(any())).thenReturn(java.util.List.of(legacyFreeSeat));
        assertServiceException(() -> service.scanJoin(1001L, 90001L,
                BarQrToken.sign("unit-secret", 2L, 600, Instant.now())), SEAT_FULL);
        verify(seatMapper, never()).update(any(), any());
    }

    @Test
    void leaveRejectsHistoricalSeatsAboveNine() {
        assertServiceException(() -> service.leave(1001L, 90001L, 2L, 10), SEAT_NOT_FOUND);
        verify(seatMapper, never()).update(any(), any());
    }

    @Test
    void scanAtOtherTableRejectsSecondSeat() {
        when(tableMapper.selectById(2L)).thenReturn(table(2L, 1001L));
        when(seatMapper.selectOne(any())).thenReturn(seat(10L, 1L, 2, 90001L));

        assertServiceException(() -> service.scanJoin(1001L, 90001L,
                        BarQrToken.sign("unit-secret", 2L, 600, Instant.now())),
                SEAT_ALREADY_OCCUPIED);
    }

    @Test
    void nullTokenAndMissingSeatUseBusinessErrors() {
        assertServiceException(() -> service.scanJoin(1001L, 90001L, null), QR_TOKEN_INVALID);

        assertServiceException(() -> service.leave(1001L, 90001L, null, 3), SEAT_NOT_FOUND);
        verify(shopService, times(2)).lockShop(1001L);
    }

    @Test
    void blankSecretRefusesQrIssuance() {
        ReflectionTestUtils.setField(service, "qrSecret", " ");
        assertServiceException(() -> service.qrToken(1001L, 2L), QR_TOKEN_INVALID);
        verifyNoInteractions(tableMapper);
    }

    @Test
    void inactiveShopCannotExposeTablesOrIssueQr() {
        doThrow(co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception(SHOP_NOT_FOUND))
                .when(shopService).requireShop(1001L);

        assertServiceException(() -> service.view(1001L), SHOP_NOT_FOUND);
        assertServiceException(() -> service.qrToken(1001L, 2L), SHOP_NOT_FOUND);
        verifyNoInteractions(tableMapper, seatMapper);
    }

    @Test
    void publicTableViewsHideOutOfRangeSeatsAndWarnIncludingSoftDeletedHistory() {
        BarTableDO table = table(2L, 1001L);
        BarSeatDO legal = seat(1L, 2L, 9, null);
        BarSeatDO legacy = seat(2L, 2L, 10, null);
        when(tableMapper.selectList(any())).thenReturn(java.util.List.of(table));
        when(tableMapper.selectOne(any())).thenReturn(table);
        when(seatMapper.selectList(any())).thenReturn(java.util.List.of(legal, legacy));
        when(seatMapper.countPhysicalRowsAbove(2L, BarSeatDO.MAX_SEAT_NO)).thenReturn(1);

        var listView = service.view(1001L).tables().get(0);
        var detailView = service.table(1001L, 2L);
        assertEquals(java.util.List.of(9), listView.seats().stream().map(BarBattlesService.SeatVO::seatNo).toList());
        assertEquals(java.util.List.of(9), detailView.seats().stream().map(BarBattlesService.SeatVO::seatNo).toList());
        assertEquals("检测到9号以外的历史座位，超出位置已隐藏，请人工核对", listView.seatConfigWarning());
        assertEquals(listView.seatConfigWarning(), detailView.seatConfigWarning());
    }

    private BarTableDO table(Long id, Long shopId) {
        BarTableDO table = new BarTableDO();
        table.setId(id);
        table.setShopId(shopId);
        table.setTableCode("T" + id);
        table.setName("测试桌");
        table.setStatus(0);
        return table;
    }

    private BarSeatDO seat(Long id, Long tableId, int seatNo, Long userId) {
        BarSeatDO seat = new BarSeatDO();
        seat.setId(id);
        seat.setShopId(1001L);
        seat.setTableId(tableId);
        seat.setSeatNo(seatNo);
        seat.setUserId(userId);
        seat.setStatus(1);
        return seat;
    }
}
