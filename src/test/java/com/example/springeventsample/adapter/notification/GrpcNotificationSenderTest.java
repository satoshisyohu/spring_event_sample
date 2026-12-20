package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.adapter.notification.v1.BatchSendNotificationsRequest;
import com.example.springeventsample.adapter.notification.v1.NotificationServiceGrpc;
import com.example.springeventsample.adapter.notification.v1.SendNotificationRequest;
import com.example.springeventsample.domain.notification.Notification;
import com.example.springeventsample.domain.notification.NotificationId;
import com.google.auth.oauth2.IdToken;
import com.google.auth.oauth2.IdTokenProvider;
import io.grpc.Metadata;
import io.grpc.Server;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrpcNotificationSenderTest {

    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private final FakeNotificationService service = new FakeNotificationService();

    private final List<String> authorizationHeaders = new CopyOnWriteArrayList<>();

    private final String serverName = InProcessServerBuilder.generateName();

    private Server server;

    @BeforeEach
    void setUp() throws IOException {
        var recordHeader = new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(
                    ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
                authorizationHeaders.add(String.valueOf(headers.get(AUTHORIZATION)));
                return next.startCall(call, headers);
            }
        };
        server = InProcessServerBuilder.forName(serverName)
                .addService(ServerInterceptors.intercept(service, recordHeader))
                .build()
                .start();
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
    }

    @Test
    void 複数の通知を1回の呼び出しでまとめて送る() {
        var defaultTimeZone = TimeZone.getDefault();
        // UTC以外にして、システムのタイムゾーンで変換することを確認する
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
        try (var sender = sender(Duration.ofSeconds(5))) {
            sender.send(List.of(
                    new Notification(NotificationId.APPLICATION_REJECTED, "42",
                            Map.of("appliedAt", "2026-01-02T09:00", "name", "テスト"),
                            LocalDateTime.of(2026, 1, 2, 9, 0, 0, 123_456_789)),
                    notification("43")));
        } finally {
            TimeZone.setDefault(defaultTimeZone);
        }

        assertEquals(1, service.batches.size());
        assertEquals(List.of("42", "43"), targetIds(service.requests));
        var request = service.requests.get(0);
        assertEquals("APPLICATION_REJECTED", request.getNotificationId());
        assertEquals("42", request.getTargetId());
        assertEquals(Map.of("appliedAt", "2026-01-02T09:00", "name", "テスト"), request.getVariablesMap());
        var expected = Instant.parse("2026-01-02T00:00:00.123456789Z");
        assertEquals(expected.getEpochSecond(), request.getOccurredAt().getSeconds());
        assertEquals(expected.getNano(), request.getOccurredAt().getNanos());
        // auth=none では認証情報を付けない
        assertEquals(List.of("null"), authorizationHeaders);
    }

    @Test
    void 空の場合は呼び出さない() {
        try (var sender = sender(Duration.ofSeconds(5))) {
            sender.send(List.of());
        }

        assertEquals(List.of(), service.batches);
    }

    @Test
    void 上限の件数を超える場合は分けて送る() {
        var notifications = notifications(GrpcNotificationSender.MAX_BATCH_SIZE * 2 + 1);

        try (var sender = sender(Duration.ofSeconds(5))) {
            sender.send(notifications);
        }

        assertEquals(List.of(GrpcNotificationSender.MAX_BATCH_SIZE, GrpcNotificationSender.MAX_BATCH_SIZE, 1),
                service.batches.stream().map(BatchSendNotificationsRequest::getRequestsCount).toList());
        assertEquals(notifications.stream().map(Notification::targetId).toList(), targetIds(service.requests));
    }

    @Test
    void 分けて送る場合は一部が失敗しても残りを送り最初の失敗を送出する() {
        var calls = new AtomicInteger();
        service.behavior = responseObserver -> {
            switch (calls.incrementAndGet()) {
                case 1 -> responseObserver.onError(Status.UNAVAILABLE.asRuntimeException());
                case 2 -> FakeNotificationService.succeed(responseObserver);
                default -> responseObserver.onError(Status.RESOURCE_EXHAUSTED.asRuntimeException());
            }
        };

        try (var sender = sender(Duration.ofSeconds(5))) {
            var e = assertThrows(StatusRuntimeException.class,
                    () -> sender.send(notifications(GrpcNotificationSender.MAX_BATCH_SIZE * 2 + 1)));

            assertEquals(Status.Code.UNAVAILABLE, e.getStatus().getCode());
            assertEquals(1, e.getSuppressed().length);
            assertEquals(Status.Code.RESOURCE_EXHAUSTED,
                    ((StatusRuntimeException) e.getSuppressed()[0]).getStatus().getCode());
        }
        assertEquals(3, service.batches.size());
    }

    @Test
    void 呼び出しのたびに期限を設定する() throws InterruptedException {
        try (var sender = sender(Duration.ofSeconds(5))) {
            sender.send(List.of(notification("1")));
            Thread.sleep(300);
            sender.send(List.of(notification("1")));
        }

        // 2回目も残り時間が減っていない
        assertEquals(2, service.remainingMillis.size());
        service.remainingMillis.forEach(remaining ->
                assertTrue(remaining > 4800 && remaining <= 5000, "remaining=" + remaining));
    }

    @Test
    void 期限内に応答がなければ例外を送出する() {
        service.behavior = responseObserver -> {
        };

        try (var sender = sender(Duration.ofMillis(200))) {
            var e = assertThrows(StatusRuntimeException.class, () -> sender.send(List.of(notification("1"))));

            assertEquals(Status.Code.DEADLINE_EXCEEDED, e.getStatus().getCode());
        }
    }

    @Test
    void サービスのエラーは例外として送出し再送しない() {
        service.behavior = responseObserver -> responseObserver.onError(
                Status.UNAVAILABLE.withDescription("テスト用のエラー").asRuntimeException());

        try (var sender = sender(Duration.ofSeconds(5))) {
            var e = assertThrows(StatusRuntimeException.class, () -> sender.send(List.of(notification("1"))));

            assertEquals(Status.Code.UNAVAILABLE, e.getStatus().getCode());
            assertEquals("テスト用のエラー", e.getStatus().getDescription());
        }
        assertEquals(1, service.batches.size());
    }

    @Test
    void 閉じるとチャネルが終了する() {
        var channel = InProcessChannelBuilder.forName(serverName).build();

        new GrpcNotificationSender(NotificationServiceGrpc.newBlockingStub(channel), Duration.ofSeconds(5)).close();

        assertTrue(channel.isTerminated());
    }

    @Test
    void IDトークンを付与して取得結果はキャッシュする() {
        var fetchCount = new AtomicInteger();
        var audiences = new ArrayList<String>();
        var token = fakeJwt(Instant.now().plus(Duration.ofHours(1)));
        IdTokenProvider provider = (audience, options) -> {
            fetchCount.incrementAndGet();
            audiences.add(audience);
            return IdToken.create(token);
        };
        // GrpcNotificationConfig と同じく、スタブに認証情報を設定する
        var stub = NotificationServiceGrpc.newBlockingStub(InProcessChannelBuilder.forName(serverName).build())
                .withCallCredentials(GrpcNotificationConfig.idTokenCallCredentials(
                        provider, "https://notification.example"));

        try (var sender = new GrpcNotificationSender(stub, Duration.ofSeconds(5))) {
            sender.send(List.of(notification("1")));
            sender.send(List.of(notification("1")));
        }

        assertEquals(List.of("Bearer " + token, "Bearer " + token), authorizationHeaders);
        assertEquals(1, fetchCount.get());
        assertEquals(List.of("https://notification.example"), audiences);
    }

    private GrpcNotificationSender sender(Duration deadline) {
        return new GrpcNotificationSender(
                NotificationServiceGrpc.newBlockingStub(InProcessChannelBuilder.forName(serverName).build()), deadline);
    }

    private static Notification notification(String targetId) {
        return new Notification(NotificationId.APPLICATION_ACCEPTED, targetId, Map.of(),
                LocalDateTime.of(2026, 1, 1, 0, 0));
    }

    private static List<Notification> notifications(int count) {
        return IntStream.range(0, count).mapToObj(i -> notification(String.valueOf(i))).toList();
    }

    private static List<String> targetIds(List<SendNotificationRequest> requests) {
        return requests.stream().map(SendNotificationRequest::getTargetId).toList();
    }

    // 署名は検証されないため、期限だけを持つ形式上のJWTを作る
    private static String fakeJwt(Instant expiration) {
        var encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"RS256\"}".getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(
                ("{\"exp\":" + expiration.getEpochSecond() + "}").getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString("signature".getBytes(StandardCharsets.UTF_8));
    }
}
