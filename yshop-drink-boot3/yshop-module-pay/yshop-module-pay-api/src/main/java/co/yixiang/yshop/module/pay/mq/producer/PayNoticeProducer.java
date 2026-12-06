package co.yixiang.yshop.module.pay.mq.producer;

import co.yixiang.yshop.framework.mq.redis.core.RedisMQTemplate;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;

@Slf4j
@Component
public class PayNoticeProducer {
    @Resource
    private RedisMQTemplate redisMQTemplate;

    /**
     * 发送已完成渠道字段校验的支付通知。
     * 外部支付通知必须包含金额和渠道身份，不能退回旧的无金额调用方式。
     */
    public void sendPayNoticeMessage(PayNoticeMessage payNoticeMessage) {
        if (payNoticeMessage == null
                || isMissingOrPadded(payNoticeMessage.getOrderId())
                || isMissingOrPadded(payNoticeMessage.getPayType())
                || (!"weixin".equals(payNoticeMessage.getPayType()) && !"alipay".equals(payNoticeMessage.getPayType()))
                || payNoticeMessage.getPaidAmountFen() == null
                || payNoticeMessage.getPaidAmountFen() <= 0L
                || !"CNY".equals(payNoticeMessage.getCurrency())
                || isMissingOrPadded(payNoticeMessage.getTransactionId())
                || isMissingOrPadded(payNoticeMessage.getMerchantId())
                || isMissingOrPadded(payNoticeMessage.getAppId())) {
            throw new IllegalArgumentException("支付通知缺少有效的渠道回执字段");
        }
        redisMQTemplate.send(payNoticeMessage);
    }

    private static boolean isMissingOrPadded(String value) {
        return value == null || value.isBlank() || !value.equals(value.trim());
    }
}
