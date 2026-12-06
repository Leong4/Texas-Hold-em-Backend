package co.yixiang.yshop.module.bar.dal.dataobject;

import lombok.Data;
import java.time.LocalDateTime;

/** Immutable entitlement snapshot plus observable delivery outcome. No logical deletion. */
@Data
public class BarOrderGrantDO {
    private String orderId;
    private Long shopId;
    private Long userId;
    private String planJson;
    private Boolean autoAllowed;
    private String status;
    private String lastError;
    private LocalDateTime updateTime;
}
