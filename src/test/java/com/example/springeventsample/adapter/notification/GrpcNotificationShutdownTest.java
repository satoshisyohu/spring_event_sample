package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.SpringEventSampleApplication;
import com.example.springeventsample.service.ApplicationFormService;
import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.Server;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class GrpcNotificationShutdownTest {

    @Test
    void 停止時は実行中と待機中の通知を送り終えてからチャネルを閉じる(CapturedOutput output) throws Exception {
        var service = new FakeNotificationService();
        var received = new CountDownLatch(1);
        service.behavior = responseObserver -> {
            received.countDown();
            // 停止処理の途中で応答する
            CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS)
                    .execute(() -> FakeNotificationService.succeed(responseObserver));
        };
        // ループバックで待ち受ける
        Server server = Grpc.newServerBuilderForPort(0, InsecureServerCredentials.create())
                .addService(service)
                .build()
                .start();

        try {
            var context = new SpringApplicationBuilder(SpringEventSampleApplication.class)
                    .web(WebApplicationType.SERVLET)
                    .run("--server.port=0",
                            // 他のテストとDBを共有しない
                            "--spring.datasource.url=jdbc:h2:mem:shutdown-test",
                            // 2件目の通知をキューで待たせる
                            "--spring.task.execution.pool.core-size=1",
                            "--notification.sender=grpc",
                            "--spring.grpc.client.channels.notification.address=localhost:" + server.getPort(),
                            "--spring.grpc.client.channels.notification.negotiation-type=plaintext");
            try (context) {
                var applicationFormService = context.getBean(ApplicationFormService.class);
                applicationFormService.apply();
                applicationFormService.apply();
                assertThat(received.await(5, TimeUnit.SECONDS)).isTrue();
            }

            assertThat(service.requests).hasSize(2);
            assertThat(output).doesNotContain("通知に失敗しました");
            assertThat(output.getOut().split("通知送信 notificationId=", -1)).hasSize(3);
        } finally {
            server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        }
    }
}
