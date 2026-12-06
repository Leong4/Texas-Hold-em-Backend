package co.yixiang.yshop.module.pay.config;

import com.egzosn.pay.spring.boot.core.MerchantPayServiceManager;
import com.egzosn.pay.spring.boot.core.PayServiceConfigurer;
import com.egzosn.pay.spring.boot.core.PayServiceManager;
import com.egzosn.pay.spring.boot.core.configurers.MerchantDetailsServiceConfigurer;
import com.egzosn.pay.spring.boot.core.configurers.PayMessageConfigurer;
import com.egzosn.pay.spring.boot.core.merchant.MerchantDetailsService;
import com.egzosn.pay.wx.api.WxPayService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class LegacyPayAutoConfigurationTest {
    private ApplicationContextRunner runner(AtomicInteger configured) {
        return new ApplicationContextRunner()
                .withBean(PayServiceConfigurer.class, () -> new PayServiceConfigurer() {
                    @Override
                    public void configure(MerchantDetailsServiceConfigurer merchants) {
                        configured.incrementAndGet();
                        merchants.inMemory();
                    }

                    @Override
                    public void configure(PayMessageConfigurer messages) {
                        configured.incrementAndGet();
                    }
                })
                .withUserConfiguration(PayAutoConfiguration.class);
    }

    @Test
    void existingConfigurerCreatesTheRealSdkManagerAndMerchantService() {
        AtomicInteger configured = new AtomicInteger();
        runner(configured).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(PayServiceManager.class);
            assertThat(context.getBean(PayServiceManager.class)).isInstanceOf(MerchantPayServiceManager.class);
            assertThat(context).hasSingleBean(MerchantDetailsService.class);
            assertThat(configured.get()).isEqualTo(2);
        });
    }

    @Test
    void applicationSuppliedManagerRetainsTheSdkOverrideContract() {
        PayServiceManager supplied = mock(PayServiceManager.class);
        runner(new AtomicInteger()).withBean(PayServiceManager.class, () -> supplied).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(PayServiceManager.class);
            assertThat(context.getBean(PayServiceManager.class)).isSameAs(supplied);
        });
    }

    @Test
    void realManagerDelegatesToTheRegisteredMerchantServiceBeforeAnyProviderCall() {
        MerchantDetailsService<?> merchants = mock(MerchantDetailsService.class);
        when(merchants.loadMerchantByMerchantId("fixture-missing"))
                .thenThrow(new IllegalArgumentException("synthetic merchant rejected"));
        runner(new AtomicInteger()).withBean(MerchantDetailsService.class, () -> merchants).run(context -> {
            assertThat(context).hasNotFailed();
            PayServiceManager manager = context.getBean(PayServiceManager.class);
            assertThatThrownBy(() -> manager.cast("fixture-missing", WxPayService.class))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("synthetic merchant rejected");
            verify(merchants).loadMerchantByMerchantId("fixture-missing");
        });
    }
}
