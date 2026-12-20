package com.example.springeventsample.adapter.analysis;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

@Configuration
@EnableResilientMethods
@EnableConfigurationProperties(AnalysisProperties.class)
public class AnalysisClientConfig {

    /**
     * {@link AnalysisApi} の定義から、RestClient で呼び出す実装を作る
     * <p>
     * Spring Boot が用意する builder を使う。トレース情報 (traceparent) をヘッダーで引き継ぐ設定が含まれる
     */
    @Bean
    AnalysisApi analysisApi(RestClient.Builder builder, AnalysisProperties properties) {
        var settings = HttpClientSettings.defaults()
                .withConnectTimeout(properties.connectTimeout())
                .withReadTimeout(properties.readTimeout());
        var restClient = builder
                .baseUrl(properties.baseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build()
                .createClient(AnalysisApi.class);
    }
}
