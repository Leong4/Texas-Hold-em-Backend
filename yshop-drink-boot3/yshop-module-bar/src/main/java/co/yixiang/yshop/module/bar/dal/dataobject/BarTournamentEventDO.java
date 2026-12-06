package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Append-only handoff and settlement review history for a Bar tournament. */
@TableName("bar_tournament_event")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarTournamentEventDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long shopId;
    private Long tableId;
    private Long tournamentId;
    private String eventType;
    /** MEMBER or ADMIN; actorId always comes from the authenticated server context. */
    private String actorType;
    private Long actorId;
    private Long fromDutyId;
    private Long toDutyId;
    /** Submission revision referenced by a review decision; null for submission and handoff events. */
    private String relatedRevision;
    /** Immutable business snapshot containing IDs and ranks only. */
    private String snapshotJson;
}
