package com.example.springeventsample.adapter.analysis;

import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import com.example.springeventsample.service.ApplicationFormAnalysisClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.validation.FieldError;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RestApplicationFormAnalysisClientTest {

    private static final LocalDateTime APPLIED_AT = LocalDateTime.of(2026, 1, 2, 9, 0);

    private static final String PREFIX = "spring.http.serviceclient.analysis.";

    private final List<String> requests = new CopyOnWriteArrayList<>();

    private final CountDownLatch release = new CountDownLatch(1);

    // 返すステータス。なくなったら 202 を返す
    private final Queue<Integer> responseStatuses = new ConcurrentLinkedQueue<>();

    // 応答を止めたリクエストがあっても、再送を受け取れるようにする
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private volatile boolean blocked;

    private HttpServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " "
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (blocked) {
                await();
            }
            var status = responseStatuses.poll();
            exchange.sendResponseHeaders(status == null ? 202 : status, -1);
            exchange.close();
        });
        server.setExecutor(executor);
        server.start();
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        server.stop(0);
        executor.shutdownNow();
    }

    @Test
    void 申込みの内容をPOSTで送る() {
        runner().run(context -> {
            context.getBean(ApplicationFormAnalysisClient.class).requestAnalysis(applicationForm());

            var appliedAt = APPLIED_AT.atZone(ZoneId.systemDefault()).toInstant();
            assertThat(requests).containsExactly("POST /api/application-analyses "
                    + "{\"applicationId\":42,\"status\":\"REJECTED\",\"appliedAt\":\"" + appliedAt + "\"}");
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {503, 504})
    void 一時的な失敗の応答なら2回まで再送する(int status) {
        responseStatuses.addAll(List.of(status, status));

        runner().run(context -> {
            context.getBean(ApplicationFormAnalysisClient.class).requestAnalysis(applicationForm());

            assertThat(requests).hasSize(3);
            assertThat(requests).containsOnly(requests.get(0));
        });
    }

    @Test
    void 再送も失敗したら最後の例外を送出する() {
        responseStatuses.addAll(List.of(504, 504, 503));

        runner().run(context -> {
            var client = context.getBean(ApplicationFormAnalysisClient.class);

            assertThatThrownBy(() -> client.requestAnalysis(applicationForm()))
                    .isInstanceOf(HttpServerErrorException.ServiceUnavailable.class);
            assertThat(requests).hasSize(3);
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 409, 500})
    void 一時的でない失敗の応答は再送せず例外を送出する(int status) {
        responseStatuses.add(status);

        runner().run(context -> {
            var client = context.getBean(ApplicationFormAnalysisClient.class);

            assertThatThrownBy(() -> client.requestAnalysis(applicationForm()))
                    .isInstanceOfSatisfying(RestClientResponseException.class,
                            e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
            assertThat(requests).hasSize(1);
        });
    }

    @Test
    void 応答がなければタイムアウトし2回まで再送する() {
        blocked = true;

        runner().withPropertyValues(PREFIX + "read-timeout=200ms").run(context -> {
            var client = context.getBean(ApplicationFormAnalysisClient.class);

            assertThatThrownBy(() -> client.requestAnalysis(applicationForm()))
                    .isInstanceOf(ResourceAccessException.class);
            assertThat(requests).hasSize(3);
        });
    }

    @ParameterizedTest
    @CsvSource({
            "base-url=, baseUrl",
            "base-url=localhost:8080, baseUrl",
            "base-url=ftp://localhost, baseUrl",
            "connect-timeout=0s, connectTimeout",
            "connect-timeout=, connectTimeout",
            "read-timeout=-1s, readTimeout",
            "read-timeout=, readTimeout"
    })
    void 設定が不正なら起動に失敗する(String property, String field) {
        runner().withPropertyValues(PREFIX + property).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause()
                    .isInstanceOfSatisfying(BindValidationException.class,
                            e -> assertThat(e.getValidationErrors().getAllErrors())
                                    .extracting(error -> ((FieldError) error).getField())
                                    .containsOnly(field));
        });
    }

    private void await() {
        try {
            release.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class,
                        HttpMessageConvertersAutoConfiguration.class, RestClientAutoConfiguration.class,
                        HttpServiceClientPropertiesAutoConfiguration.class, HttpServiceClientAutoConfiguration.class))
                .withPropertyValues(
                        PREFIX + "base-url=http://localhost:" + server.getAddress().getPort() + "/api",
                        PREFIX + "connect-timeout=1s",
                        PREFIX + "read-timeout=3s")
                .withUserConfiguration(AnalysisClientConfig.class, RestApplicationFormAnalysisClient.class);
    }

    private static ApplicationForm applicationForm() {
        return new ApplicationForm(42L, ApplicationStatus.REJECTED, APPLIED_AT, APPLIED_AT);
    }
}
