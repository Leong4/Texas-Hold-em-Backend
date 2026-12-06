package co.yixiang.yshop.module.pay.config.handlers;

import co.yixiang.yshop.module.pay.mq.producer.PayNoticeProducer;
import com.egzosn.pay.common.api.PayMessageHandler;
import com.egzosn.pay.common.api.PayService;
import com.egzosn.pay.common.bean.PayOutMessage;
import com.egzosn.pay.common.exception.PayErrorException;
import com.egzosn.pay.wx.bean.WxPayMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 微信支付回调处理器。 */
@Component
@Slf4j
public class WxPayMessageHandler implements PayMessageHandler<WxPayMessage, PayService> {

    private final PayNoticeProducer payNoticeProducer;

    public WxPayMessageHandler(PayNoticeProducer payNoticeProducer) {
        this.payNoticeProducer = payNoticeProducer;
    }

    @Override
    public PayOutMessage handle(WxPayMessage payMessage, Map<String, Object> context, PayService payService) throws PayErrorException {
        if (payMessage == null || !"SUCCESS".equals(payMessage.getResultCode())) {
            return payService.getPayOutMessage("FAIL", "失败");
        }

        try {
            payNoticeProducer.sendPayNoticeMessage(PayNoticeReceiptSupport.fromWechat(payMessage, payService));
            return payService.getPayOutMessage("SUCCESS", "OK");
        } catch (IllegalArgumentException exception) {
            log.warn("Rejecting invalid WeChat payment notice before queueing");
            return payService.getPayOutMessage("FAIL", "失败");
        }
    }
}
