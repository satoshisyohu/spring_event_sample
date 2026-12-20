package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.domain.notification.NotificationSender;
import com.google.auth.oauth2.IdTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.ssl.SslAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.boot.grpc.client.autoconfigure.GrpcClientAutoConfiguration;
import org.springframework.boot.grpc.client.autoconfigure.GrpcClientProperties;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class GrpcNotificationConfigTest {

    private final AtomicInteger loadCount = new AtomicInteger();

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            // application.yml の既定値も読み込む
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(SslAutoConfiguration.class, GrpcClientAutoConfiguration.class))
            // テストのクラスパスにある grpc-inprocess の生成元は使わない
            .withPropertyValues("spring.grpc.client.inprocess.enabled=false")
            // 実際の認証情報は読み込まない
            .withBean(GrpcNotificationConfig.IdTokenProviderLoader.class, () -> () -> {
                loadCount.incrementAndGet();
                IdTokenProvider provider = (audience, options) -> {
                    throw new AssertionError("起動時にIDトークンは取得しない");
                };
                return provider;
            })
            .withUserConfiguration(LoggingNotificationSender.class, GrpcNotificationConfig.class);

    @Test
    void 指定がなければログに出力する() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(NotificationSender.class);
            assertThat(context).hasSingleBean(LoggingNotificationSender.class);
        });
    }

    @Test
    void grpcを指定するとgRPCで送る() {
        runner.withPropertyValues("notification.sender=grpc").run(context -> {
            assertThat(context).hasSingleBean(NotificationSender.class);
            assertThat(context).hasSingleBean(GrpcNotificationSender.class);

            var channel = notificationChannel(context);
            assertThat(channel.getTarget()).isEqualTo("localhost:8081");
            // TLS を既定にする
            assertThat(channel.getSsl().getEnabled()).isTrue();
            var grpc = context.getBean(GrpcNotificationProperties.class);
            assertThat(grpc.auth()).isEqualTo(GrpcNotificationProperties.AuthType.NONE);
            assertThat(grpc.deadline()).isEqualTo(Duration.ofSeconds(10));
            assertThat(loadCount).hasValue(0);
        });
    }

    @Test
    void CloudRunの環境変数で設定できる() {
        Map<String, Object> variables = new HashMap<>(Map.of(
                "NOTIFICATION_SENDER", "grpc",
                "SPRING_GRPC_CLIENT_CHANNEL_NOTIFICATION_TARGET", "notification.example:443",
                "SPRING_GRPC_CLIENT_CHANNEL_NOTIFICATION_SSL_ENABLED", "true",
                "NOTIFICATION_GRPC_AUTH", "google-id-token",
                "NOTIFICATION_GRPC_AUDIENCE", "https://notification.example",
                "NOTIFICATION_GRPC_DEADLINE", "15s"));

        withEnvironmentVariables(variables).run(context -> {
            assertThat(context).hasSingleBean(GrpcNotificationSender.class);
            var channel = notificationChannel(context);
            assertThat(channel.getTarget()).isEqualTo("notification.example:443");
            assertThat(channel.getSsl().getEnabled()).isTrue();
            assertThat(context.getBean(GrpcNotificationProperties.class)).isEqualTo(
                    new GrpcNotificationProperties(GrpcNotificationProperties.AuthType.GOOGLE_ID_TOKEN,
                            "https://notification.example", Duration.ofSeconds(15)));
            assertThat(loadCount).hasValue(1);
        });
    }

    @Test
    void 手元では環境変数でTLSを使わない設定にできる() {
        withEnvironmentVariables(Map.of(
                "NOTIFICATION_SENDER", "grpc",
                "SPRING_GRPC_CLIENT_CHANNEL_NOTIFICATION_SSL_ENABLED", "false"))
                .run(context -> {
                    assertThat(context).hasSingleBean(GrpcNotificationSender.class);
                    assertThat(notificationChannel(context).getSsl().getEnabled()).isFalse();
                });
    }

    @Test
    void IDトークン認証はTLSが必要() {
        runner.withPropertyValues("notification.sender=grpc", "notification.grpc.auth=google-id-token",
                        "notification.grpc.audience=https://notification.example",
                        "spring.grpc.client.channel.notification.ssl.enabled=false")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("TLS が必要です");
                    assertThat(loadCount).hasValue(0);
                });
    }

    private ApplicationContextRunner withEnvironmentVariables(Map<String, Object> variables) {
        return runner.withInitializer(context -> context.getEnvironment().getPropertySources().replace(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables)));
    }

    private static GrpcClientProperties.Channel notificationChannel(ApplicationContext context) {
        return context.getBean(GrpcClientProperties.class).getChannel().get(GrpcNotificationConfig.CHANNEL_NAME);
    }
}
