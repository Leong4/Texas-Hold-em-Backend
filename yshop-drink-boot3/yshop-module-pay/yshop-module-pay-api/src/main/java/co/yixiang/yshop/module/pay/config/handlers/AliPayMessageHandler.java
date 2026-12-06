package co.yixiang.yshop.module.pay.config.handlers;

import co.yixiang.yshop.module.pay.mq.producer.PayNoticeProducer;
import com.egzosn.pay.ali.api.AliPayService;
import com.egzosn.pay.ali.bean.AliPayMessage;
import com.egzosn.pay.common.api.PayMessageHandler;
import com.egzosn.pay.common.bean.PayOutMessage;
import com.egzosn.pay.common.exception.PayErrorException;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 支付宝支付回调处理器。 */
@Component
public class AliPayMessageHandler implements PayMessageHandler<AliPayMessage, AliPayService> {

    private final PayNoticeProducer payNoticeProducer;

    public AliPayMessageHandler(PayNoticeProducer payNoticeProducer) {
        this.payNoticeProducer = payNoticeProducer;
    }

    @Override
    public PayOutMessage handle(AliPayMessage payMessage, Map<String, Object> context, AliPayService payService) throws PayErrorException {
        if (payMessage == null
                || (!"TRADE_SUCCESS".equals(payMessage.getTradeStatus())
                && !"TRADE_FINISHED".equals(payMessage.getTradeStatus()))) {
            return payService.getPayOutMessage("fail", "失败");
        }

        try {
            payNoticeProducer.sendPayNoticeMessage(PayNoticeReceiptSupport.fromAlipay(payMessage, payService));
            return payService.getPayOutMessage("success", "成功");
        } catch (IllegalArgumentException exception) {
            return payService.getPayOutMessage("fail", "失败");
        }
    }
}
