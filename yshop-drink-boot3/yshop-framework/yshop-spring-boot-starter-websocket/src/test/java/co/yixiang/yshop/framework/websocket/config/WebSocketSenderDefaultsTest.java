package co.yixiang.yshop.framework.websocket.config;

import co.yixiang.yshop.framework.websocket.core.sender.WebSocketMessageSender;
import co.yixiang.yshop.framework.websocket.core.sender.local.LocalWebSocketMessageSender;
import co.yixiang.yshop.framework.mq.redis.core.RedisMQTemplate;
import co.yixiang.yshop.framework.websocket.core.sender.redis.RedisWebSocketMessageSender;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class WebSocketSenderDefaultsTest {
    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withClassLoader(new FilteredClassLoader(
                    "org.springframework.kafka", "org.springframework.amqp", "org.apache.rocketmq"))
            .withUserConfiguration(YshopWebSocketAutoConfiguration.class);

    @Test
    void missingSenderTypeUsesOnlyLocalOnTheActualLeanRuntimeClasspath() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(WebSocketMessageSender.class);
            assertThat(context).hasSingleBean(LocalWebSocketMessageSender.class);
        });
    }

    @Test
    void explicitLocalUsesOnlyLocalWithoutOptionalBrokerLibraries() {
        runner.withPropertyValues("yshop.websocket.sender-type=local").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(WebSocketMessageSender.class);
            assertThat(context).hasSingleBean(LocalWebSocketMessageSender.class);
        });
    }

    @Test
    void explicitRedisUsesOnlyRedisWithTheExistingTemplateContract() {
        runner.withPropertyValues("yshop.websocket.sender-type=redis")
                .withBean(RedisMQTemplate.class, () -> mock(RedisMQTemplate.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(WebSocketMessageSender.class);
                    assertThat(context).hasSingleBean(RedisWebSocketMessageSender.class);
                    assertThat(context).doesNotHaveBean(LocalWebSocketMessageSender.class);
                });
    }

    @Test
    void disabledWebsocketDoesNotCreateASender() {
        runner.withPropertyValues("yshop.websocket.enable=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(WebSocketMessageSender.class);
        });
    }
}
