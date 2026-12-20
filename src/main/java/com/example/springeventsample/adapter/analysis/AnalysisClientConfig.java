package com.example.springeventsample.adapter.analysis;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer;
import org.springframework.web.service.registry.ImportHttpServices;

/**
 * 分析サービスのクライアントを登録する
 * <p>
 * {@link AnalysisApi} の実装は {@link ImportHttpServices} で作る。接続先とタイムアウトは、
 * グループ名と同じ名前の spring.http.serviceclient.analysis で指定する。トレース情報 (traceparent) は、
 * Spring Boot が RestClient に適用する設定が、ヘッダーで引き継ぐ
 */
@Configuration
@EnableResilientMethods
@ImportHttpServices(group = AnalysisClientConfig.GROUP_NAME, types = AnalysisApi.class)
public class AnalysisClientConfig {

    static final String GROUP_NAME = "analysis";

    /**
     * 分析サービスの RestClient だけに、インターセプターを適用する
     * <p>
     * Spring Boot が設定するすべての RestClient に適用する場合は、代わりに RestClientCustomizer のBeanを登録する
     */
    @Bean
    RestClientHttpServiceGroupConfigurer analysisClientInterceptors() {
        return groups -> groups.filterByName(GROUP_NAME)
                .forEachClient((group, builder) -> builder.requestInterceptor(new RestCallLoggingInterceptor()));
    }
}
