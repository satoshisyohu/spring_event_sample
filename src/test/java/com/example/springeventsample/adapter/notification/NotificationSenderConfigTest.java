package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.notification.NotificationSender;
import com.google.auth.oauth2.IdTokenProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationSenderConfigTest {

    private final AtomicInteger loadCount = new AtomicInteger();

    // 実際の認証情報は読み込まない
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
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

            var grpc = context.getBean(NotificationProperties.class).grpc();
            assertThat(grpc.target()).isEqualTo("localhost:8081");
            assertThat(grpc.plaintext()).isFalse();
            assertThat(grpc.auth()).isEqualTo(NotificationProperties.AuthType.NONE);
            assertThat(grpc.deadline()).isEqualTo(Duration.ofSeconds(10));
            assertThat(loadCount).hasValue(0);
        });
    }

    @Test
    void CloudRunの環境変数で設定できる() {
        Map<String, Object> variables = new HashMap<>(Map.of(
                "NOTIFICATION_SENDER", "grpc",
                "NOTIFICATION_GRPC_TARGET", "notification.example:443",
                "NOTIFICATION_GRPC_PLAINTEXT", "false",
                "NOTIFICATION_GRPC_AUTH", "google-id-token",
                "NOTIFICATION_GRPC_AUDIENCE", "https://notification.example",
                "NOTIFICATION_GRPC_DEADLINE", "15s"));

        runner.withInitializer(context -> context.getEnvironment().getPropertySources().replace(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        new SystemEnvironmentPropertySource(
                                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables)))
                .run(context -> {
                    assertThat(context).hasSingleBean(GrpcNotificationSender.class);
                    assertThat(context.getBean(NotificationProperties.class).grpc()).isEqualTo(
                            new NotificationProperties.Grpc("notification.example:443", false,
                                    NotificationProperties.AuthType.GOOGLE_ID_TOKEN,
                                    "https://notification.example", Duration.ofSeconds(15)));
                    assertThat(loadCount).hasValue(1);
                });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            notification.grpc.target=                       | notification.grpc.target
            notification.grpc.target=https://example.com    | notification.grpc.target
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
    void IDトークン認証はplaintextと併用できない() {
        runner.withPropertyValues("notification.sender=grpc", "notification.grpc.auth=google-id-token",
                        "notification.grpc.audience=https://notification.example",
                        "notification.grpc.plaintext=true")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("併用できません");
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

    @ParameterizedTest
    @CsvSource({
            "notification.sender=grcp, notification.sender",
            "notification.grpc.auth=unknown, notification.grpc.auth"
    })
    void 未定義の値を指定すると起動に失敗する(String property, String name) {
        runner.withPropertyValues("notification.sender=grpc", property).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(name);
        });
    }
}
