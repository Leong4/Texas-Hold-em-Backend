package co.yixiang.yshop.module.bar.dal.dataobject.clock;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 盲注时钟场次：一次 open → close；模板快照隔离，进行中不受模板热更影响。 */
@Data
@TableName("bar_clock_session")
public class BarClockSessionDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long shopId;
    private Long deviceId;
    private Long tableId;
    private String tableCode;
    private String tableName;
    private Long templateId;
    private String templateCode;
    private Integer templateVersion;
    private String templateSnapshot;
    /** 1进行中 2已暂停 3已结束 */
    private Integer status;
    private Integer levelIndex;
    private Integer levelRemainingSec;
    private Integer elapsedSec;
    private LocalDateTime startedAt;
    private LocalDateTime levelStartedAt;
    private LocalDateTime endedAt;
    private LocalDateTime lastReportAt;
    private Long seq;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
