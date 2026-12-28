package com.example.springeventsample;

import com.example.springeventsample.adapter.entity.ApplicationFormEntity;
import com.example.springeventsample.adapter.notification.FakeNotificationService;
import com.example.springeventsample.adapter.repository.ApplicationFormJpaRepository;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import com.example.springeventsample.domain.customer.Customer;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import com.example.springeventsample.service.CustomerQuery;
import com.sun.net.httpserver.HttpServer;
import io.grpc.Grpc;
import io.grpc.InsecureServerCredentials;
import io.grpc.Server;
import io.grpc.Status;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

/**
 * 申込みのリクエストから、DBへの登録、通知サービス (gRPC) と分析サービス (REST) への送信までを通して確認する
 * <p>
 * アプリケーションは実際のポートで起動し、外部のサービスだけをテスト用のサーバーに置き換える。
 * 顧客情報の取得は仮実装で接続先がないため、Spy で結果を変える
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // 他のテストとDBを共有しない
        "spring.datasource.url=jdbc:h2:mem:application-form-it",
        "notification.sender=grpc",
        "spring.grpc.client.channel.notification.ssl.enabled=false"
})
@AutoConfigureRestTestClient
class ApplicationFormApiIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private static final FakeNotificationService notificationService = new FakeNotificationService();

    // 分析サービスが受け取ったリクエスト
    private static final List<AnalysisCall> analysisCalls = new CopyOnWriteArrayList<>();

    private static volatile int analysisResponseStatus;

    private static Server notificationServer;

    private static HttpServer analysisServer;

    @Autowired
    private RestTestClient client;

    @Autowired
    private ApplicationFormJpaRepository repository;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoSpyBean
    private CustomerQuery customerQuery;

    @BeforeAll
    static void startExternalServices() throws IOException {
        notificationServer = Grpc.newServerBuilderForPort(0, InsecureServerCredentials.create())
                .addService(notificationService)
                .build()
                .start();

        analysisServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        analysisServer.createContext("/", exchange -> {
            analysisCalls.add(new AnalysisCall(
                    exchange.getRequestMethod() + " " + exchange.getRequestURI(),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            exchange.sendResponseHeaders(analysisResponseStatus, -1);
            exchange.close();
        });
        analysisServer.start();
    }

    @AfterAll
    static void stopExternalServices() throws InterruptedException {
        analysisServer.stop(0);
        notificationServer.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
    }

    @DynamicPropertySource
    static void externalServiceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.grpc.client.channel.notification.target",
                () -> "localhost:" + notificationServer.getPort());
        registry.add("spring.http.serviceclient.analysis.base-url",
                () -> "http://localhost:" + analysisServer.getAddress().getPort());
    }

    @BeforeEach
    void setUp() {
        repository.deleteAll();
        notificationService.batches.clear();
        notificationService.requests.clear();
        notificationService.behavior = FakeNotificationService::succeed;
        analysisCalls.clear();
        analysisResponseStatus = 202;
    }

    @ParameterizedTest
    @CsvSource({
            "ACTIVE, APPLIED, APPLICATION_ACCEPTED",
            "SUSPENDED, REJECTED, APPLICATION_REJECTED"
    })
    void 申込みを登録し判定結果を通知サービスと分析サービスに送る(
            String customerStatus, ApplicationStatus expectedStatus, String expectedNotificationId) {
        doReturn(new Customer(customerStatus)).when(customerQuery).findCustomer();

        var response = apply();

        assertThat(response.status()).isEqualTo(expectedStatus);
        var saved = assertOnlySaved(response);
        awaitExternalCalls();

        var notification = notificationService.requests.get(0);
        assertThat(notification.getNotificationId()).isEqualTo(expectedNotificationId);
        assertThat(notification.getTargetId()).isEqualTo(String.valueOf(response.applicationId()));
        assertThat(notification.getVariablesMap()).containsOnlyKeys("appliedAt");
        assertSameTime(toInstant(LocalDateTime.parse(notification.getVariablesMap().get("appliedAt"))),
                saved.getAppliedAt());
        assertSameTime(Instant.ofEpochSecond(
                        notification.getOccurredAt().getSeconds(), notification.getOccurredAt().getNanos()),
                saved.getUpdatedAt());

        var analysisCall = analysisCalls.get(0);
        assertThat(analysisCall.request()).isEqualTo("POST /application-analyses");
        var analysis = objectMapper.readTree(analysisCall.body());
        assertThat(analysis.propertyNames()).containsExactlyInAnyOrder("applicationId", "status", "appliedAt");
        assertThat(analysis.path("applicationId").asLong()).isEqualTo(response.applicationId());
        assertThat(analysis.path("status").asString()).isEqualTo(expectedStatus.name());
        assertSameTime(Instant.parse(analysis.path("appliedAt").asString()), saved.getAppliedAt());
    }

    @Test
    void 外部サービスがどちらも失敗しても申込みは成功する() {
        notificationService.behavior = observer -> observer.onError(Status.UNAVAILABLE.asRuntimeException());
        // 再送の対象にならないステータスにする
        analysisResponseStatus = 500;

        var response = apply();

        assertThat(response.status()).isEqualTo(ApplicationStatus.APPLIED);
        awaitExternalCalls();
        assertOnlySaved(response);
    }

    @Test
    void 顧客情報を取得できなければ500を返し登録も送信もしない() {
        doThrow(new IllegalStateException("テスト用の顧客情報の取得失敗")).when(customerQuery).findCustomer();

        client.post().uri("/applications").exchange()
                .expectStatus().isEqualTo(500)
                .expectBody().json(
                        "{\"errorCode\":\"SYSTEM_ERROR\",\"errorMessage\":\"システムエラーが発生しました\"}",
                        JsonCompareMode.STRICT);

        assertThat(repository.findAll()).isEmpty();
        // 送信は非同期のため、しばらく待っても届かないことを確認する
        await().during(Duration.ofMillis(500)).atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(notificationService.requests).isEmpty();
            assertThat(analysisCalls).isEmpty();
        });
    }

    private ApplicationFormResponseDto apply() {
        var response = client.post().uri("/applications").exchange()
                .expectStatus().isOk()
                .expectBody(ApplicationFormResponseDto.class)
                .returnResult()
                .getResponseBody();
        assertThat(response).isNotNull();
        return response;
    }

    private ApplicationFormEntity assertOnlySaved(ApplicationFormResponseDto response) {
        var records = repository.findAll();
        assertThat(records).singleElement().satisfies(saved -> {
            assertThat(saved.getId()).isEqualTo(response.applicationId());
            assertThat(saved.getStatus()).isEqualTo(response.status());
        });
        return records.get(0);
    }

    // 申込み1件につき、通知と分析の依頼は1件ずつ届く
    private static void awaitExternalCalls() {
        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(notificationService.requests).hasSize(1);
            assertThat(analysisCalls).hasSize(1);
        });
    }

    // DBの日時はマイクロ秒に丸められるため、丸め誤差を許容する
    private static void assertSameTime(Instant actual, LocalDateTime saved) {
        assertThat(actual).isCloseTo(toInstant(saved), within(1, ChronoUnit.MICROS));
    }

    private static Instant toInstant(LocalDateTime dateTime) {
        return dateTime.atZone(ZoneId.systemDefault()).toInstant();
    }

    private record AnalysisCall(String request, String body) {
    }
}
