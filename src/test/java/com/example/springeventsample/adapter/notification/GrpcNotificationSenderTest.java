package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.notification.Notification;
import com.example.springeventsample.notification.NotificationId;
import com.google.auth.oauth2.IdToken;
import com.google.auth.oauth2.IdTokenProvider;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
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
    void 通知の内容をリクエストに変換して送る() {
        var defaultTimeZone = TimeZone.getDefault();
        // UTC以外にして、システムのタイムゾーンで変換することを確認する
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
        try (var sender = sender(Duration.ofSeconds(5))) {
            sender.send(new Notification(NotificationId.APPLICATION_REJECTED, "42",
                    Map.of("appliedAt", "2026-01-02T09:00", "name", "テスト"),
                    LocalDateTime.of(2026, 1, 2, 9, 0, 0, 123_456_789)));
        } finally {
            TimeZone.setDefault(defaultTimeZone);
        }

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
    void 呼び出しのたびに期限を設定する() throws InterruptedException {
        try (var sender = sender(Duration.ofSeconds(5))) {
            sender.send(notification());
            Thread.sleep(300);
            sender.send(notification());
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
            var e = assertThrows(StatusRuntimeException.class, () -> sender.send(notification()));

            assertEquals(Status.Code.DEADLINE_EXCEEDED, e.getStatus().getCode());
        }
    }

    @Test
    void サービスのエラーは例外として送出し再送しない() {
        service.behavior = responseObserver -> responseObserver.onError(
                Status.UNAVAILABLE.withDescription("テスト用のエラー").asRuntimeException());

        try (var sender = sender(Duration.ofSeconds(5))) {
            var e = assertThrows(StatusRuntimeException.class, () -> sender.send(notification()));

            assertEquals(Status.Code.UNAVAILABLE, e.getStatus().getCode());
            assertEquals("テスト用のエラー", e.getStatus().getDescription());
        }
        assertEquals(1, service.requests.size());
    }

    @Test
    void 閉じるとチャネルが終了する() {
        var channel = InProcessChannelBuilder.forName(serverName).build();

        new GrpcNotificationSender(channel, Duration.ofSeconds(5)).close();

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
        var callCredentials = GrpcNotificationConfig.idTokenCallCredentials(provider, "https://notification.example");
        var attachCredentials = new ClientInterceptor() {
            @Override
            public <Q, R> ClientCall<Q, R> interceptCall(
                    MethodDescriptor<Q, R> method, CallOptions callOptions, Channel next) {
                return next.newCall(method, callOptions.withCallCredentials(callCredentials));
            }
        };
        ManagedChannel channel = InProcessChannelBuilder.forName(serverName).intercept(attachCredentials).build();

        try (var sender = new GrpcNotificationSender(channel, Duration.ofSeconds(5))) {
            sender.send(notification());
            sender.send(notification());
        }

        assertEquals(List.of("Bearer " + token, "Bearer " + token), authorizationHeaders);
        assertEquals(1, fetchCount.get());
        assertEquals(List.of("https://notification.example"), audiences);
    }

    private GrpcNotificationSender sender(Duration deadline) {
        return new GrpcNotificationSender(InProcessChannelBuilder.forName(serverName).build(), deadline);
    }

    private static Notification notification() {
        return new Notification(NotificationId.APPLICATION_ACCEPTED, "1", Map.of(),
                LocalDateTime.of(2026, 1, 1, 0, 0));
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
