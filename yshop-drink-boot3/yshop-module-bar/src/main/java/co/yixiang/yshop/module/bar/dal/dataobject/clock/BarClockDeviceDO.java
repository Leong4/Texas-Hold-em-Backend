package co.yixiang.yshop.module.bar.dal.dataobject.clock;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 盲注时钟电视设备；token 只存 sha256。同台号仅一台 status=1（应用层保证：配对即踢旧设备）。 */
@Data
@TableName("bar_clock_device")
public class BarClockDeviceDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long shopId;
    private String deviceNo;
    private String name;
    private Long tableId;
    private String tableCode;
    private String tableName;
    private String tokenHash;
    /** 0待配对 1已绑定 2停用 */
    private Integer status;
    private String appVersion;
    private LocalDateTime lastSeenAt;
    private String lastIp;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
