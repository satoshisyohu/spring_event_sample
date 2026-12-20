package com.example.springeventsample.adapter.analysis;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.CancellationException;

@Configuration
@EnableRetry
@EnableConfigurationProperties(AnalysisProperties.class)
public class AnalysisClientConfig {

    /**
     * {@link AnalysisApi} の定義から、RestClient で呼び出す実装を作る
     * <p>
     * Spring Boot が用意する builder を使う。トレース情報 (traceparent) をヘッダーで引き継ぐ設定が含まれる
     */
    @Bean
    AnalysisApi analysisApi(RestClient.Builder builder, AnalysisProperties properties) {
        var settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(properties.connectTimeout())
                .withReadTimeout(properties.readTimeout());
        var restClient = builder
                .baseUrl(properties.baseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .requestInterceptor(AnalysisClientConfig::convertCancellation)
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build()
                .createClient(AnalysisApi.class);
    }

    /**
     * タイムアウトの例外を、他の通信エラーと同じ IOException に揃える。揃えないと、再送の対象にならない
     * <p>
     * Spring Framework 6.2.9 以前は、タイムアウトのタイミングによって CancellationException がそのまま送出される。
     * 6.2.10 以降に更新したら削除する
     */
    private static ClientHttpResponse convertCancellation(
            HttpRequest request, byte[] body, ClientHttpRequestExecution execution) throws IOException {
        try {
            return execution.execute(request, body);
        } catch (CancellationException e) {
            var timeout = new HttpTimeoutException("Request timed out");
            timeout.initCause(e);
            throw timeout;
        }
    }
}
