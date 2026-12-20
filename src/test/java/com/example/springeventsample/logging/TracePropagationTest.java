package com.example.springeventsample.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.example.springeventsample.adapter.notification.v1.BatchSendNotificationsRequest;
import com.example.springeventsample.adapter.notification.v1.BatchSendNotificationsResponse;
import com.example.springeventsample.adapter.notification.v1.NotificationServiceGrpc;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HTTP のリクエストから、gRPC と REST の呼び出しまで、同じトレース ID になることを確認する
 * <p>
 * SpringBootTest はトレースを無効にするため、アプリケーションを直接起動する
 */
class TracePropagationTest {

    private static final Metadata.Key<String> TRACEPARENT =
            Metadata.Key.of("traceparent", Metadata.ASCII_STRING_MARSHALLER);

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Test
    void リクエストと非同期の処理とgRPCとRESTの呼び出しが同じトレースIDになる() throws Exception {
        var received = new LinkedBlockingQueue<String>();
        var service = new NotificationServiceGrpc.NotificationServiceImplBase() {
            @Override
            public void batchSendNotifications(BatchSendNotificationsRequest request,
                                               StreamObserver<BatchSendNotificationsResponse> responseObserver) {
                responseObserver.onNext(BatchSendNotificationsResponse.getDefaultInstance());
                responseObserver.onCompleted();
            }
        };
        var recordHeader = new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(
                    ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
                received.add(String.valueOf(headers.get(TRACEPARENT)));
                return next.startCall(call, headers);
            }
        };
        Server server = Grpc.newServerBuilderForPort(0, InsecureServerCredentials.create())
                .addService(ServerInterceptors.intercept(service, recordHeader))
                .build()
                .start();

        var receivedByAnalysis = new LinkedBlockingQueue<String>();
        var analysisServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        analysisServer.createContext("/", exchange -> {
            receivedByAnalysis.add(String.valueOf(exchange.getRequestHeaders().getFirst("traceparent")));
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
        });
        analysisServer.start();

        try {
            var context = new SpringApplicationBuilder(com.example.springeventsample.SpringEventSampleApplication.class)
                    .run("--server.port=0",
                            // 他のテストとDBを共有しない
                            "--spring.datasource.url=jdbc:h2:mem:trace-test",
                            // 非同期の処理で同じスレッドを使い回し、前のトレース情報が残らないことも確認する
                            "--spring.task.execution.pool.core-size=1",
                            "--notification.sender=grpc",
                            "--spring.grpc.client.channels.notification.address=localhost:" + server.getPort(),
                            "--spring.grpc.client.channels.notification.negotiation-type=plaintext",
                            "--analysis.base-url=http://localhost:" + analysisServer.getAddress().getPort());
            var logs = new JsonLogAppender();
            var rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
            logs.setContext(rootLogger.getLoggerContext());
            logs.start();
            rootLogger.addAppender(logs);
            try (context) {
                var port = context.getEnvironment().getRequiredProperty("local.server.port");
                var uri = URI.create("http://localhost:" + port + "/applications");
                var client = HttpClient.newHttpClient();

                // 呼び出し元のトレース ID を引き継ぐ
                post(client, HttpRequest.newBuilder(uri)
                        .header("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01"));
                assertThat(received.poll(5, TimeUnit.SECONDS)).startsWith("00-" + TRACE_ID + "-");
                assertThat(receivedByAnalysis.poll(5, TimeUnit.SECONDS)).startsWith("00-" + TRACE_ID + "-");

                // 指定がなければ、新しいトレース ID を発行する
                post(client, HttpRequest.newBuilder(uri));
                var second = received.poll(5, TimeUnit.SECONDS);
                assertThat(second).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}");
                var secondTraceId = second.split("-")[1];
                assertThat(secondTraceId).isNotEqualTo(TRACE_ID);
                assertThat(receivedByAnalysis.poll(5, TimeUnit.SECONDS)).startsWith("00-" + secondTraceId + "-");

                // 停止すると非同期の通知の完了を待つため、停止してからログを確認する
                context.close();
                assertTraceIds(logs, "コントローラーの処理を開始します", TRACE_ID, secondTraceId);
                assertTraceIds(logs, "コントローラーの処理を終了します", TRACE_ID, secondTraceId);
                assertTraceIds(logs, "通知送信 ", TRACE_ID, secondTraceId);
                assertTraceIds(logs, "分析依頼 ", TRACE_ID, secondTraceId);
            } finally {
                rootLogger.detachAppender(logs);
            }
        } finally {
            analysisServer.stop(0);
            server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        }
    }

    private static void post(HttpClient client, HttpRequest.Builder request) throws Exception {
        var response = client.send(request.POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
    }

    private static void assertTraceIds(JsonLogAppender logs, String messagePrefix, String... traceIds) {
        List<JsonNode> entries = logs.lines.stream()
                .map(TracePropagationTest::parse)
                .filter(entry -> entry.path("message").asText().startsWith(messagePrefix))
                .toList();

        assertThat(entries).extracting(entry -> entry.path("traceId").asText()).containsExactly(traceIds);
        assertThat(entries).extracting(entry -> entry.path("logging.googleapis.com/trace").asText())
                .containsExactly(Arrays.stream(traceIds)
                        .map(id -> "projects/sample-project/traces/" + id)
                        .toArray(String[]::new));
    }

    private static JsonNode parse(String line) {
        try {
            return new ObjectMapper().readTree(line);
        } catch (JsonProcessingException e) {
            throw new AssertionError(line, e);
        }
    }

    /**
     * 出力した時点のスレッドで JSON に変換して保持する。ログの設定は、他のテストと共有するため変更しない
     */
    private static class JsonLogAppender extends AppenderBase<ILoggingEvent> {

        final List<String> lines = new CopyOnWriteArrayList<>();

        private final CloudLoggingFormatter formatter = new CloudLoggingFormatter(
                new MockEnvironment().withProperty("GOOGLE_CLOUD_PROJECT", "sample-project"));

        @Override
        protected void append(ILoggingEvent event) {
            lines.add(formatter.format(event));
        }
    }
}
