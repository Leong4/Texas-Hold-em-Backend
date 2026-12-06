package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 局-玩家关联（买位/入座/下位明细）
 */
@TableName("bar_round_player")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarRoundPlayerDO extends BaseDO {

    @TableId
    private Long id;
    /** 对局编号（bar_tournament.id） */
    private Long tournamentId;
    private Long shopId;
    /** 玩家会员编号（工作人员本人占座参玩亦记一条） */
    private Long userId;
    /** 座位号 1-9（实际有效范围由该桌受管座位决定） */
    private Integer seatNo;
    /** 座位所在桌号（冗余，便于按桌查） */
    private Long seatTableId;
    /** 加入方式 SEAT 开局占座 / REVIVAL 中途买复活套餐加入 */
    private String joinType;
    /** 0 在场 1 下位 2 结算离场 */
    private Integer status;
    /** 入局时间（开局快照或中途加入） */
    private LocalDateTime joinTime;
    /** 下位/离场时间 */
    private LocalDateTime elimTime;
    /** 中途加入核销复活套餐的资产流水（bar_asset_flow.id）；开局占座为 null */
    private Long buyTicketFlowId;
}
