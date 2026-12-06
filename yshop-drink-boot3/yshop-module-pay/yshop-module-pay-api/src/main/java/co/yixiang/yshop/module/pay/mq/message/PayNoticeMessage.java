package co.yixiang.yshop.module.pay.mq.message;

import co.yixiang.yshop.framework.mq.redis.core.stream.AbstractRedisStreamMessage;
import lombok.Data;

import jakarta.validation.constraints.NotNull;

@Data
public class PayNoticeMessage extends AbstractRedisStreamMessage {

    /**
     * 订单编号
     */
    @NotNull(message = "订单编号编号不能为空")
    private String orderId;

    //支付类型
    private String payType;

    /** 渠道确认的订单总额（微信 total_fee，非 cash_fee），单位为分。 */
    private Long paidAmountFen;

    /** 渠道结算币种。 */
    private String currency;

    /** 渠道交易号。 */
    private String transactionId;

    /** 已校验的渠道商户号。 */
    private String merchantId;

    /** 已校验的渠道应用 ID。 */
    private String appId;

    @Override
    public String getStreamKey() {
        return "order.pay.notice";
    }
}
