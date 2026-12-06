package co.yixiang.yshop.module.order.dal.dataobject.recharge;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 酒馆余额充值单（#033）：RC 前缀 out_trade_no；入账幂等以单状态 + transaction_id 双保险。 */
@Data
@TableName("yshop_recharge_order")
public class RechargeOrderDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String outTradeNo;
    private Long uid;
    private Long amountFen;
    /** CREATED / PAID / CLOSED */
    private String status;
    private String transactionId;
    private LocalDateTime paidTime;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
    private Boolean deleted;
}
