package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.domain.notification.NotificationSender;
import com.google.auth.oauth2.IdTokenProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.ssl.SslAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.grpc.autoconfigure.client.GrpcClientAutoConfiguration;
import org.springframework.grpc.autoconfigure.client.GrpcClientProperties;
import org.springframework.grpc.client.NegotiationType;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationSenderConfigTest {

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
            .withUserConfiguration(NotificationSenderConfig.class, LoggingNotificationSender.class,
                    GrpcNotificationConfig.class);

    @Test
    void 指定がなければログに出力する() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(NotificationSender.class);
            assertThat(context).hasSingleBean(LoggingNotificationSender.class);
        });
    }

    @Test
    void loggingの場合はgRPCの設定を検証しない() {
        runner.withPropertyValues("notification.sender=logging", "notification.grpc.auth=google-id-token")
                .run(context -> assertThat(context).hasSingleBean(LoggingNotificationSender.class));
    }

    @Test
    void grpcを指定するとgRPCで送る() {
        runner.withPropertyValues("notification.sender=grpc").run(context -> {
            assertThat(context).hasSingleBean(NotificationSender.class);
            assertThat(context).hasSingleBean(GrpcNotificationSender.class);

            var channel = notificationChannel(context);
            assertThat(channel.getAddress()).isEqualTo("localhost:8081");
            // TLS を既定にする
            assertThat(channel.getNegotiationType()).isEqualTo(NegotiationType.TLS);
            var grpc = context.getBean(NotificationProperties.class).grpc();
            assertThat(grpc.auth()).isEqualTo(NotificationProperties.AuthType.NONE);
            assertThat(grpc.deadline()).isEqualTo(Duration.ofSeconds(10));
            assertThat(loadCount).hasValue(0);
        });
    }

    @Test
    void CloudRunの環境変数で設定できる() {
        Map<String, Object> variables = new HashMap<>(Map.of(
                "NOTIFICATION_SENDER", "grpc",
                "SPRING_GRPC_CLIENT_CHANNELS_NOTIFICATION_ADDRESS", "notification.example:443",
                "SPRING_GRPC_CLIENT_CHANNELS_NOTIFICATION_NEGOTIATIONTYPE", "tls",
                "NOTIFICATION_GRPC_AUTH", "google-id-token",
                "NOTIFICATION_GRPC_AUDIENCE", "https://notification.example",
                "NOTIFICATION_GRPC_DEADLINE", "15s"));

        withEnvironmentVariables(variables).run(context -> {
            assertThat(context).hasSingleBean(GrpcNotificationSender.class);
            var channel = notificationChannel(context);
            assertThat(channel.getAddress()).isEqualTo("notification.example:443");
            assertThat(channel.getNegotiationType()).isEqualTo(NegotiationType.TLS);
            assertThat(context.getBean(NotificationProperties.class).grpc()).isEqualTo(
                    new NotificationProperties.Grpc(NotificationProperties.AuthType.GOOGLE_ID_TOKEN,
                            "https://notification.example", Duration.ofSeconds(15)));
            assertThat(loadCount).hasValue(1);
        });
    }

    @Test
    void 手元では環境変数でTLSを使わない設定にできる() {
        withEnvironmentVariables(Map.of(
                "NOTIFICATION_SENDER", "grpc",
                "SPRING_GRPC_CLIENT_CHANNELS_NOTIFICATION_NEGOTIATIONTYPE", "plaintext"))
                .run(context -> {
                    assertThat(context).hasSingleBean(GrpcNotificationSender.class);
                    assertThat(NotificationProperties.Grpc.usesTls(notificationChannel(context))).isFalse();
                });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            spring.grpc.client.channels.notification.address=                       | spring.grpc.client.channels.notification.address
            spring.grpc.client.channels.notification.address=https://example.com    | spring.grpc.client.channels.notification.address
            notification.grpc.deadline=0s                   | notification.grpc.deadline
            notification.grpc.deadline=-1s                  | notification.grpc.deadline
            """)
    void gRPCの設定が不正なら起動に失敗する(String property, String message) {
        runner.withPropertyValues("notification.sender=grpc", property).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining(message);
        });
    }

    @Test
    void IDトークン認証はTLSが必要() {
        runner.withPropertyValues("notification.sender=grpc", "notification.grpc.auth=google-id-token",
                        "notification.grpc.audience=https://notification.example",
                        "spring.grpc.client.channels.notification.negotiation-type=plaintext")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("TLS が必要です");
                    assertThat(loadCount).hasValue(0);
                });
    }

    @ParameterizedTest
    @CsvSource({"notification.grpc.audience=", "notification.grpc.deadline=10s"})
    void IDトークン認証はaudienceが必須(String property) {
        runner.withPropertyValues("notification.sender=grpc", "notification.grpc.auth=google-id-token", property)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .hasMessageContaining("notification.grpc.audience が必須です");
                });
    }

    private ApplicationContextRunner withEnvironmentVariables(Map<String, Object> variables) {
        return runner.withInitializer(context -> context.getEnvironment().getPropertySources().replace(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables)));
    }

    private static GrpcClientProperties.ChannelConfig notificationChannel(ApplicationContext context) {
        return context.getBean(GrpcClientProperties.class).getChannel(NotificationProperties.CHANNEL_NAME);
    }

    @ParameterizedTest
    @CsvSource({
            "notification.sender=grcp, notification.sender",
            "notification.grpc.auth=unknown, notification.grpc.auth",
            "spring.grpc.client.channels.notification.negotiation-type=unknown, negotiation-type"
    })
    void 未定義の値を指定すると起動に失敗する(String property, String name) {
        runner.withPropertyValues("notification.sender=grpc", property).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(name);
        });
    }
}
