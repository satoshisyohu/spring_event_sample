package com.example.springeventsample.adapter.analysis;

import com.example.springeventsample.adapter.analysis.AnalysisApi.AnalysisRequest;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.registry.ImportHttpServices;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class RestCallLoggingInterceptorTest {

    private static final String LOG_PREFIX = "REST呼び出し method=POST, path=/api/application-analyses";

    private final AtomicInteger requestCount = new AtomicInteger();

    // 返すステータス。なくなったら 202 を返す
    private final Queue<Integer> responseStatuses = new ConcurrentLinkedQueue<>();

    private HttpServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requestCount.incrementAndGet();
            var status = responseStatuses.poll();
            exchange.sendResponseHeaders(status == null ? 202 : status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void 再送を含めて分析サービスの呼び出しごとにログに出力する(CapturedOutput output) {
        responseStatuses.addAll(List.of(503));

        runner().run(context -> {
            context.getBean(AnalysisApi.class).requestAnalysis(new AnalysisRequest(42L, "APPLIED", Instant.EPOCH));

            assertThat(requestCount).hasValue(2);
            assertThat(output).containsOnlyOnce(LOG_PREFIX + ", status=503, elapsedMillis=");
            assertThat(output).containsOnlyOnce(LOG_PREFIX + ", status=202, elapsedMillis=");
        });
    }

    @Test
    void 応答がない場合は例外の種類を出力し例外はそのまま送出する(CapturedOutput output) {
        var request = new MockClientHttpRequest(HttpMethod.POST, "/api/application-analyses?token=secret");
        var failure = new ConnectException("テスト用の接続失敗");

        assertThatThrownBy(() -> new RestCallLoggingInterceptor().intercept(request, new byte[0], (req, body) -> {
            throw failure;
        })).isSameAs(failure);

        assertThat(output).containsOnlyOnce(LOG_PREFIX + ", status=ConnectException, elapsedMillis=");
        assertThat(output).doesNotContain("secret");
    }

    @Test
    void 他のグループには適用しない(CapturedOutput output) {
        runner().run(context -> {
            context.getBean(OtherApi.class).call();

            assertThat(requestCount).hasValue(1);
            assertThat(output).doesNotContain("REST呼び出し");
        });
    }

    private ApplicationContextRunner runner() {
        var baseUrl = "http://localhost:" + server.getAddress().getPort() + "/api";
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class,
                        HttpMessageConvertersAutoConfiguration.class, RestClientAutoConfiguration.class,
                        HttpServiceClientPropertiesAutoConfiguration.class, HttpServiceClientAutoConfiguration.class))
                .withPropertyValues(
                        "spring.http.serviceclient.analysis.base-url=" + baseUrl,
                        "spring.http.serviceclient.other.base-url=" + baseUrl)
                .withUserConfiguration(AnalysisClientConfig.class, OtherClientConfig.class);
    }

    @Configuration
    @ImportHttpServices(group = "other", types = OtherApi.class)
    static class OtherClientConfig {
    }

    interface OtherApi {

        @PostExchange("/other")
        void call();
    }
}
