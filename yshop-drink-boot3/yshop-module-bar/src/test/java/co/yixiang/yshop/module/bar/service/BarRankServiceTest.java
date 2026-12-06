package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.module.bar.dal.dataobject.BarRankScoreDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarMemberAssetMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarRankScoreMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarScoreFlowMapper;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BarRankServiceTest extends co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest {

    private final BarScoreFlowMapper scoreFlowMapper = mock(BarScoreFlowMapper.class);
    private final BarRankScoreMapper rankScoreMapper = mock(BarRankScoreMapper.class);
    private final BarMemberAssetMapper assetMapper = mock(BarMemberAssetMapper.class);
    private final BarSeasonService seasonService = mock(BarSeasonService.class);
    private final MemberUserApi memberUserApi = mock(MemberUserApi.class);
    private final BarRankService service = new BarRankService(
            scoreFlowMapper, rankScoreMapper, assetMapper, seasonService, memberUserApi);

    @Test
    void totalRankingAddsGlobalRankAndUnit() {
        var season = new co.yixiang.yshop.module.bar.dal.dataobject.BarSeasonDO();
        season.setId(7L);
        when(seasonService.currentSeason(1001L)).thenReturn(season);
        BarRankScoreDO second = score(2L, 90002L, 20, LocalDateTime.of(2026, 10, 13, 12, 0));
        Page<BarRankScoreDO> page = new Page<>(2, 1);
        page.setRecords(List.of(second));
        page.setTotal(2);
        when(rankScoreMapper.selectPage(any(Page.class), any())).thenReturn(page);
        when(memberUserApi.getUserMap(any())).thenReturn(Map.of(90002L, member(90002L, "乙")));

        var result = service.rankings(1001L, "tier", "total", pageParam(2, 1));

        assertEquals(2, result.getList().get(0).rank());
        assertEquals(20L, result.getList().get(0).value());
        assertEquals("分", result.getList().get(0).unit());
        // 2026-11-16：头像必须随榜单回传（此前固定 null，小程序只能显示默认头像）
        assertEquals("https://example.test/avatar.png", result.getList().get(0).avatar());
        verify(rankScoreMapper).selectPage(any(Page.class), any());
    }

    @Test
    void myRankUsesSameTieOrderAndReturnsNullRankWithoutRecord() {
        var season = new co.yixiang.yshop.module.bar.dal.dataobject.BarSeasonDO();
        season.setId(7L);
        when(seasonService.currentSeason(1001L)).thenReturn(season);
        BarRankScoreDO mine = score(2L, 90002L, 20, LocalDateTime.of(2026, 10, 13, 12, 0));
        when(rankScoreMapper.selectOne(any())).thenReturn(mine);
        when(rankScoreMapper.selectCount(any())).thenReturn(1L);
        when(memberUserApi.getUser(90002L)).thenReturn(member(90002L, "乙"));

        var result = service.myRank(1001L, 90002L, "tier", "total");

        assertEquals(2, result.rank());
        assertEquals(20L, result.value());
        assertEquals("分", result.unit());

        when(rankScoreMapper.selectOne(any())).thenReturn(null);
        var empty = service.myRank(1001L, 90003L, "tier", "total");
        assertNull(empty.rank());
        assertEquals(0L, empty.value());
    }

    @Test
    void invalidBoardIsRejectedBeforeDatabaseAccess() {
        assertServiceException(() -> service.rankings(1001L, "unknown", "total", pageParam(1, 10)),
                INVALID_ARGUMENT);
        verifyNoInteractions(seasonService, rankScoreMapper, scoreFlowMapper, assetMapper);
    }

    @Test
    void cardRankingOnlyAcceptsTotalPeriod() {
        for (String period : List.of("week", "month")) {
            assertServiceException(() -> service.rankings(1001L, "card", period, pageParam(1, 10)),
                    INVALID_ARGUMENT);
            assertServiceException(() -> service.myRank(1001L, 90001L, "card", period),
                    INVALID_ARGUMENT);
        }
        verifyNoInteractions(seasonService, rankScoreMapper, scoreFlowMapper, assetMapper);
    }

    @Test
    void privateLoopbackAvatarIsSuppressed() {
        // 历史内测数据里的内网头像地址在真机不可达，必须回落为无头像
        assertNull(BarRankService.publicAvatar("http://127.0.0.1:8443/admin-api/infra/file/1/get/a.png"));
        assertNull(BarRankService.publicAvatar("http://localhost/a.png"));
        assertNull(BarRankService.publicAvatar("   "));
        assertEquals("https://shangshui.online/x.png",
                BarRankService.publicAvatar(" https://shangshui.online/x.png "));
    }

    private PageParam pageParam(int pageNo, int pageSize) {
        PageParam param = new PageParam();
        param.setPageNo(pageNo);
        param.setPageSize(pageSize);
        return param;
    }

    private BarRankScoreDO score(Long id, Long userId, int value, LocalDateTime reachedTime) {
        BarRankScoreDO score = new BarRankScoreDO();
        score.setId(id);
        score.setShopId(1001L);
        score.setSeasonId(7L);
        score.setUserId(userId);
        score.setScore(value);
        score.setScoreReachedTime(reachedTime);
        return score;
    }

    private MemberUserRespDTO member(Long id, String nickname) {
        MemberUserRespDTO member = new MemberUserRespDTO();
        member.setId(id);
        member.setNickname(nickname);
        member.setAvatar("https://example.test/avatar.png");
        member.setStatus(0);
        return member;
    }
}
