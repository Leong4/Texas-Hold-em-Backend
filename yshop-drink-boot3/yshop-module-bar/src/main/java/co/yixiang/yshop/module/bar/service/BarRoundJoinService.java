package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.BarRoundPlayerDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarRoundPlayerMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;

/**
 * 局-玩家入局钩子（B2a）：核销占座成功后，若该桌存在进行中局则追加/复位局内玩家。
 * 仅依赖两个 Mapper，供 BarAdmissionService.claim 复用，不引入工作人员鉴权链。
 */
@Service
@RequiredArgsConstructor
public class BarRoundJoinService {

    /** join_type：SEAT 开局占座快照 / REVIVAL 局中后入座（对应决策#1/#6/#9） */
    public static final String JOIN_SEAT = "SEAT";
    public static final String JOIN_REVIVAL = "REVIVAL";

    private final BarTournamentMapper tournaments;
    private final BarRoundPlayerMapper roundPlayers;

    /**
     * 入局钩子（决策#1/#6/#9）：该桌存在进行中局时，核销占座成功即入局。
     * 简化口径：局中后入座一律 join_type=REVIVAL（开局快照的才是 SEAT）；
     * 无进行中局则空操作。同一局同一玩家仅一行（uk_round_user），
     * 下位后买复活套餐重入时原行复位在场并更新座位。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void onSeatClaimed(Long shopId, Long tableId, Long userId, int seatNo, Long ticketFlowId) {
        if (shopId == null || tableId == null || userId == null || ticketFlowId == null || ticketFlowId <= 0) {
            throw exception(INVALID_ARGUMENT);
        }
        BarTournamentDO round = tournaments.selectList(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getShopId, shopId).eq(BarTournamentDO::getTableId, tableId)
                .eq(BarTournamentDO::getStatus, 1).orderByDesc(BarTournamentDO::getId)
                .last("LIMIT 1")).stream().findFirst().orElse(null);
        if (round == null) return; // 无进行中局：普通入座，不入局
        LocalDateTime now = co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now().withNano(0);
        BarRoundPlayerDO existing = roundPlayers.selectOne(new LambdaQueryWrapper<BarRoundPlayerDO>()
                .eq(BarRoundPlayerDO::getTournamentId, round.getId())
                .eq(BarRoundPlayerDO::getUserId, userId).last("LIMIT 1"));
        if (existing == null) {
            BarRoundPlayerDO player = new BarRoundPlayerDO();
            player.setTournamentId(round.getId()); player.setShopId(shopId);
            player.setUserId(userId); player.setSeatNo(seatNo); player.setSeatTableId(tableId);
            player.setJoinType(JOIN_REVIVAL); player.setStatus(0); player.setJoinTime(now);
            player.setBuyTicketFlowId(ticketFlowId);
            roundPlayers.insert(player);
        } else {
            // 下位后买复活套餐再入座：同一行复位在场（保留首入局痕迹，elim 归零重计）
            roundPlayers.update(null, new LambdaUpdateWrapper<BarRoundPlayerDO>()
                    .eq(BarRoundPlayerDO::getId, existing.getId())
                    .set(BarRoundPlayerDO::getSeatNo, seatNo)
                    .set(BarRoundPlayerDO::getJoinType, JOIN_REVIVAL)
                    .set(BarRoundPlayerDO::getStatus, 0)
                    .set(BarRoundPlayerDO::getJoinTime, now)
                    .set(BarRoundPlayerDO::getBuyTicketFlowId, ticketFlowId)
                    .set(BarRoundPlayerDO::getElimTime, null));
        }
    }
}
