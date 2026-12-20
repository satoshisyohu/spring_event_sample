package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.adapter.notification.v1.NotificationServiceGrpc;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.IdTokenCredentials;
import com.google.auth.oauth2.IdTokenProvider;
import io.grpc.CallCredentials;
import io.grpc.ManagedChannelBuilder;
import io.grpc.auth.MoreCallCredentials;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.grpc.client.autoconfigure.GrpcClientProperties;
import org.springframework.grpc.client.GrpcChannelBuilderCustomizer;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.grpc.client.ImportGrpcClients;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.function.Supplier;

/**
 * notification.sender=grpc の場合に、gRPCで通知を送る
 * <p>
 * スタブは {@link ImportGrpcClients} で作る。チャネルの設定 (接続先、TLS) は
 * spring.grpc.client.channel.notification で指定する。トレース情報 (traceparent) は、
 * Spring Boot が登録する ObservationGrpcClientInterceptor が、呼び出しのメタデータで引き継ぐ
 */
@Slf4j
@Configuration
@ConditionalOnProperty(name = "notification.sender", havingValue = "grpc")
@ImportGrpcClients(target = NotificationProperties.CHANNEL_NAME,
        types = NotificationServiceGrpc.NotificationServiceBlockingStub.class)
public class GrpcNotificationConfig {

    private static final String SENDER_BEAN_NAME = "grpcNotificationSender";

    @Bean(SENDER_BEAN_NAME)
    GrpcNotificationSender grpcNotificationSender(NotificationProperties properties,
                                                  GrpcClientProperties clientProperties,
                                                  ObjectProvider<NotificationServiceGrpc.NotificationServiceBlockingStub> stubProvider,
                                                  ObjectProvider<IdTokenProviderLoader> idTokenProviderLoader) {
        var grpc = properties.grpc();
        var channel = clientProperties.getChannel().get(NotificationProperties.CHANNEL_NAME);
        grpc.validate(channel);

        // スタブを作るとチャネルも作られるため、設定を検証してから取得する
        var stub = stubProvider.getObject();
        if (grpc.auth() == NotificationProperties.AuthType.GOOGLE_ID_TOKEN) {
            var loader = idTokenProviderLoader.getIfAvailable(
                    () -> GrpcNotificationConfig::applicationDefaultIdTokenProvider);
            stub = stub.withCallCredentials(idTokenCallCredentials(loader.get(), grpc.audience()));
        }

        log.info("通知をgRPCで送信します target={}, tls={}, auth={}, deadline={}",
                channel.getTarget(), NotificationProperties.Grpc.usesTls(channel), grpc.auth(), grpc.deadline());

        return new GrpcNotificationSender(stub, grpc.deadline());
    }

    /**
     * 通知サービスのチャネルだけに、インターセプターを適用する
     * <p>
     * すべてのチャネルに適用する場合は、代わりに ClientInterceptor のBeanへ @GlobalClientInterceptor を付ける。
     * スタブの withInterceptors は使わない。スタブのチャネルが ManagedChannel ではなくなり、
     * {@link GrpcNotificationSender#close()} でチャネルを閉じられなくなる
     */
    @Bean
    <T extends ManagedChannelBuilder<T>> GrpcChannelBuilderCustomizer<T> notificationChannelInterceptors() {
        return (channelName, builder) -> {
            if (NotificationProperties.CHANNEL_NAME.equals(channelName)) {
                builder.intercept(new GrpcCallLoggingInterceptor());
            }
        };
    }

    /**
     * 停止時は、非同期の通知を実行するスレッドプールを破棄 (完了を待機) してから、チャネルを閉じる
     * <p>
     * 「スレッドプールは送信Beanとチャネルの生成元に依存する」と登録すると、Springは依存する側を先に破棄する。
     * チャネルは送信Beanが閉じるが、生成元 ({@link GrpcChannelFactory}) も破棄時にチャネルを閉じるため、両方を登録する
     */
    @Bean
    static BeanFactoryPostProcessor grpcNotificationShutdownOrder() {
        return beanFactory -> {
            var executor = TaskExecutionAutoConfiguration.APPLICATION_TASK_EXECUTOR_BEAN_NAME;
            beanFactory.registerDependentBean(SENDER_BEAN_NAME, executor);
            for (var channelFactory : beanFactory.getBeanNamesForType(GrpcChannelFactory.class, true, false)) {
                beanFactory.registerDependentBean(channelFactory, executor);
            }
        };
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
