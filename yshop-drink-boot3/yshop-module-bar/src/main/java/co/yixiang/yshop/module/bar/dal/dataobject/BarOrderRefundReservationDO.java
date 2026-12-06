package co.yixiang.yshop.module.bar.dal.dataobject;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class BarOrderRefundReservationDO {
    private String orderId;
    private String outRefundNo;
    private String status;
    private String originalGrantStatus;
    private String planJson;
    private Boolean assetsReserved;
    private String lastError;
    private LocalDateTime updateTime;
}
