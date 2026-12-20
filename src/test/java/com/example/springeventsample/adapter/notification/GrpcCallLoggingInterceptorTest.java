package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.adapter.notification.v1.BatchSendNotificationsRequest;
import com.example.springeventsample.adapter.notification.v1.NotificationServiceGrpc;
import com.example.springeventsample.domain.notification.Notification;
import com.example.springeventsample.domain.notification.NotificationId;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.ManagedChannel;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.ssl.SslAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.autoconfigure.client.GrpcClientAutoConfiguration;
import org.springframework.grpc.client.GlobalClientInterceptor;
import org.springframework.grpc.client.GrpcChannelFactory;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class GrpcCallLoggingInterceptorTest {

    private static final String LOG_PREFIX = "gRPC呼び出し method=notification.v1.NotificationService/BatchSendNotifications";

    private final FakeNotificationService service = new FakeNotificationService();

    private Server server;

    @BeforeEach
    void setUp() throws IOException {
        server = Grpc.newServerBuilderForPort(0, InsecureServerCredentials.create())
                .addService(service)
                .build()
                .start();
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
    }

    @Test
    void 通知の呼び出しをログに出力する(CapturedOutput output) {
        runner().run(context -> {
            context.getBean(GrpcNotificationSender.class).send(List.of(notification()));

            assertThat(output).containsOnlyOnce(LOG_PREFIX + ", status=OK, elapsedMillis=");
        });
    }

    @Test
    void 失敗した呼び出しもステータスを出力し例外はそのまま送出する(CapturedOutput output) {
        service.behavior = responseObserver -> responseObserver.onError(Status.UNAVAILABLE.asRuntimeException());

        runner().run(context -> {
            var sender = context.getBean(GrpcNotificationSender.class);

            assertThatThrownBy(() -> sender.send(List.of(notification())))
                    .isInstanceOfSatisfying(StatusRuntimeException.class,
                            e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.UNAVAILABLE));
            assertThat(output).containsOnlyOnce(LOG_PREFIX + ", status=UNAVAILABLE, elapsedMillis=");
        });
    }

    @Test
    void 他のチャネルには適用しない(CapturedOutput output) {
        runner().run(context -> {
            var globalInterceptor = context.getBean(CountingInterceptor.class);
            // チャネルは、生成元がコンテキストの終了時に閉じる
            var other = context.getBean(GrpcChannelFactory.class).createChannel("other");
            NotificationServiceGrpc.newBlockingStub(other)
                    .batchSendNotifications(BatchSendNotificationsRequest.getDefaultInstance());

            assertThat(service.batches).hasSize(1);
            assertThat(output).doesNotContain(LOG_PREFIX);
            assertThat(globalInterceptor.count).hasValue(1);

            // @GlobalClientInterceptor は、どちらのチャネルにも適用される
            context.getBean(GrpcNotificationSender.class).send(List.of(notification()));
            assertThat(output).containsOnlyOnce(LOG_PREFIX);
            assertThat(globalInterceptor.count).hasValue(2);
        });
    }

    @Test
    void インターセプターを適用してもスタブからチャネルを閉じられる() {
        runner().run(context -> {
            var stub = context.getBean(NotificationServiceGrpc.NotificationServiceBlockingStub.class);
            assertThat(stub.getChannel()).isInstanceOf(ManagedChannel.class);

            context.getBean(GrpcNotificationSender.class).close();

            assertThat(((ManagedChannel) stub.getChannel()).isTerminated()).isTrue();
        });
    }

    private ApplicationContextRunner runner() {
        var address = "localhost:" + server.getPort();
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withConfiguration(AutoConfigurations.of(SslAutoConfiguration.class, GrpcClientAutoConfiguration.class))
                .withPropertyValues(
                        "notification.sender=grpc",
                        "spring.grpc.client.inprocess.enabled=false",
                        "spring.grpc.client.channels.notification.address=" + address,
                        "spring.grpc.client.channels.notification.negotiation-type=plaintext",
                        "spring.grpc.client.channels.other.address=" + address,
                        "spring.grpc.client.channels.other.negotiation-type=plaintext")
                .withUserConfiguration(NotificationSenderConfig.class, GrpcNotificationConfig.class,
                        GlobalInterceptorConfig.class);
    }

    private static Notification notification() {
        return new Notification(NotificationId.APPLICATION_ACCEPTED, "1", Map.of(),
                LocalDateTime.of(2026, 1, 1, 0, 0));
    }

    @Configuration
    static class GlobalInterceptorConfig {

        @Bean
        @GlobalClientInterceptor
        CountingInterceptor countingInterceptor() {
            return new CountingInterceptor();
        }
    }

    static class CountingInterceptor implements ClientInterceptor {

        final AtomicInteger count = new AtomicInteger();

        @Override
        public <Q, R> ClientCall<Q, R> interceptCall(
                MethodDescriptor<Q, R> method, CallOptions callOptions, Channel next) {
            count.incrementAndGet();
            return next.newCall(method, callOptions);
        }
    }
}
