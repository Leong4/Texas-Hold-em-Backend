package co.yixiang.yshop.module.pay.v3;

import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WechatV3GatewaySpringWiringTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(WechatV3GatewayImpl.class);

    @Test
    void springCreatesDisabledGatewayWithoutAnyMerchantCredentials() {
        runner.withBean(WechatV3Properties.class, WechatV3Properties::new).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(WechatV3Gateway.class);
            WechatV3Gateway gateway = context.getBean(WechatV3Gateway.class);
            assertThat(gateway.isEnabled()).isFalse();
            assertThatThrownBy(() -> gateway.prepay(null))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("微信支付V3未启用");
        });
    }

    @Test
    void springUsesProductionConstructorAndRejectsEnabledIncompleteConfiguration() {
        runner.withBean(WechatV3Properties.class, () -> {
            WechatV3Properties properties = new WechatV3Properties();
            properties.setEnabled(true);
            return properties;
        }).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    // 修复批次2：validateProperties 现保留完整 cause 链，root cause 即校验异常本体
                    .hasRootCauseInstanceOf(IllegalArgumentException.class)
                    .hasStackTraceContaining("微信支付渠道事实无效");
        });
    }
}
