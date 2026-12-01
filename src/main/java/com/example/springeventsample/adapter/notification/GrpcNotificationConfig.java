package com.example.springeventsample.adapter.notification;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.IdTokenCredentials;
import com.google.auth.oauth2.IdTokenProvider;
import io.grpc.CallCredentials;
import io.grpc.ChannelCredentials;
import io.grpc.CompositeChannelCredentials;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.TlsChannelCredentials;
import io.grpc.auth.MoreCallCredentials;
import io.micrometer.core.instrument.binder.grpc.ObservationGrpcClientInterceptor;
import io.micrometer.observation.ObservationRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Supplier;

/**
 * notification.sender=grpc の場合に、gRPCで通知を送る
 */
@Slf4j
@Configuration
@ConditionalOnProperty(name = "notification.sender", havingValue = "grpc")
public class GrpcNotificationConfig {

    private static final String SENDER_BEAN_NAME = "grpcNotificationSender";

    @Bean(SENDER_BEAN_NAME)
    GrpcNotificationSender grpcNotificationSender(NotificationProperties properties,
                                                  ObjectProvider<IdTokenProviderLoader> idTokenProviderLoader,
                                                  ObjectProvider<ObservationRegistry> observationRegistry) {
        var grpc = properties.grpc();
        grpc.validate();

        ChannelCredentials credentials = grpc.plaintext()
                ? InsecureChannelCredentials.create()
                : TlsChannelCredentials.create();
        if (grpc.auth() == NotificationProperties.AuthType.GOOGLE_ID_TOKEN) {
            var loader = idTokenProviderLoader.getIfAvailable(
                    () -> GrpcNotificationConfig::applicationDefaultIdTokenProvider);
            credentials = CompositeChannelCredentials.create(
                    credentials, idTokenCallCredentials(loader.get(), grpc.audience()));
        }

        log.info("通知をgRPCで送信します target={}, plaintext={}, auth={}, deadline={}",
                grpc.target(), grpc.plaintext(), grpc.auth(), grpc.deadline());

        var channel = Grpc.newChannelBuilder(grpc.target(), credentials)
                // 呼び出しのメタデータ (traceparent) で、トレース情報を引き継ぐ
                .intercept(new ObservationGrpcClientInterceptor(
                        observationRegistry.getIfAvailable(() -> ObservationRegistry.NOOP)))
                .build();
        return new GrpcNotificationSender(channel, grpc.deadline());
    }

    /**
     * 停止時は、非同期の通知を実行するスレッドプールを破棄 (完了を待機) してから、チャネルを閉じる
     * <p>
     * 「スレッドプールは送信Beanに依存する」と登録すると、Springは依存する側を先に破棄する
     */
    @Bean
    static BeanFactoryPostProcessor grpcNotificationShutdownOrder() {
        return beanFactory -> beanFactory.registerDependentBean(
                SENDER_BEAN_NAME, TaskExecutionAutoConfiguration.APPLICATION_TASK_EXECUTOR_BEAN_NAME);
    }

    /**
     * IDトークンの取得、キャッシュ、期限切れ前の更新はライブラリが行う
     */
    static CallCredentials idTokenCallCredentials(IdTokenProvider provider, String audience) {
        return MoreCallCredentials.from(IdTokenCredentials.newBuilder()
                .setIdTokenProvider(provider)
                .setTargetAudience(audience)
                .build());
    }

    // Cloud Run ではメタデータサーバーの認証情報になる
    private static IdTokenProvider applicationDefaultIdTokenProvider() {
        try {
            var credentials = GoogleCredentials.getApplicationDefault();
            if (credentials instanceof IdTokenProvider provider) {
                return provider;
            }
            throw new IllegalStateException("Application Default Credentials はIDトークンを発行できません: "
                    + credentials.getClass().getSimpleName());
        } catch (IOException e) {
            throw new UncheckedIOException("Application Default Credentials を取得できません", e);
        }
    }

    /**
     * IDトークンの発行元。テストで差し替える場合のみBeanを登録する
     */
    interface IdTokenProviderLoader extends Supplier<IdTokenProvider> {
    }
}
