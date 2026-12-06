package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTableDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarSeatMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTableMapper;
import co.yixiang.yshop.module.bar.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 桌台删除守卫（2026-11-10 店主需求）：有人入座/局未结束拒绝；空桌物理清座位+桌台软删。
 */
class BarTableDeleteTest extends BaseMockitoUnitTest {

    private final BarTableMapper tableMapper = Mockito.mock(BarTableMapper.class);
    private final BarSeatMapper seatMapper = Mockito.mock(BarSeatMapper.class);
    private final co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper tournamentMapper =
            Mockito.mock(co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper.class);
    private final BarShopService shopService = Mockito.mock(BarShopService.class);
    private final MemberUserApi memberUserApi = Mockito.mock(MemberUserApi.class);
    private final BarBattlesService service = new BarBattlesService(tableMapper, seatMapper, tournamentMapper, shopService, memberUserApi);

    private BarTableDO table(Long id) {
        BarTableDO t = new BarTableDO();
        t.setId(id);
        t.setShopId(1001L);
        t.setTableCode("T9");
        return t;
    }

    private BarSeatDO seat(int no, Long userId, Integer status) {
        BarSeatDO s = new BarSeatDO();
        s.setId((long) no);
        s.setShopId(1001L);
        s.setTableId(9L);
        s.setSeatNo(no);
        s.setUserId(userId);
        s.setStatus(status);
        return s;
    }

    @BeforeEach
    void setUp() {
        Mockito.when(tableMapper.selectById(9L)).thenReturn(table(9L));
        Mockito.when(tableMapper.selectById(404L)).thenReturn(null);
    }

    @Test
    void occupiedSeatBlocksDelete() {
        Mockito.when(seatMapper.selectList(any())).thenReturn(List.of(seat(1, 90001L, 1), seat(2, null, 0)));
        Mockito.when(tournamentMapper.selectCount(any())).thenReturn(0L);
        ServiceException ex = assertThrows(ServiceException.class, () -> service.deleteTable(1001L, 9L));
        assertEquals(ErrorCodeConstants.TABLE_DELETE_BLOCKED.getCode(), ex.getCode());
        Mockito.verify(seatMapper, Mockito.never()).physicalDeleteById(Mockito.anyLong());
        Mockito.verify(tableMapper, Mockito.never()).deleteById(Mockito.anyLong());
    }

    @Test
    void liveRoundBlocksDelete() {
        Mockito.when(seatMapper.selectList(any())).thenReturn(List.of(seat(1, null, 0)));
        Mockito.when(tournamentMapper.selectCount(any())).thenReturn(1L);
        ServiceException ex = assertThrows(ServiceException.class, () -> service.deleteTable(1001L, 9L));
        assertEquals(ErrorCodeConstants.TABLE_DELETE_BLOCKED.getCode(), ex.getCode());
    }

    @Test
    void emptyTableDeletesPhysicallyAndSoftly() {
        Mockito.when(seatMapper.selectList(any())).thenReturn(List.of(seat(1, null, 0), seat(2, null, 0)));
        Mockito.when(tournamentMapper.selectCount(any())).thenReturn(0L);
        service.deleteTable(1001L, 9L);
        Mockito.verify(seatMapper).physicalDeleteSoftDeletedByTableId(9L);
        Mockito.verify(seatMapper).physicalDeleteById(1L);
        Mockito.verify(seatMapper).physicalDeleteById(2L);
        Mockito.verify(tableMapper).deleteById(9L);
    }

    @Test
    void missingTableRefused() {
        assertThrows(ServiceException.class, () -> service.deleteTable(1001L, 404L));
        Mockito.verify(tableMapper, Mockito.never()).deleteById(Mockito.anyLong());
    }
}
