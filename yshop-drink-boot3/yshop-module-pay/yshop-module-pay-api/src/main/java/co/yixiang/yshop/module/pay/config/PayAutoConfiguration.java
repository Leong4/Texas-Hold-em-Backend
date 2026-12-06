package co.yixiang.yshop.module.pay.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Load the legacy SDK configuration whose spring.factories entry is no longer discovered. */
@Configuration(proxyBeanMethods = false)
@Import(com.egzosn.pay.spring.boot.autoconfigue.PayAutoConfiguration.class)
public class PayAutoConfiguration {
}
