package com.example.springeventsample.adapter.analysis;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.web.service.registry.ImportHttpServices;

/**
 * 分析サービスのクライアントを登録する
 * <p>
 * {@link AnalysisApi} の実装は {@link ImportHttpServices} で作る。接続先とタイムアウトは
 * spring.http.serviceclient.analysis で指定する。トレース情報 (traceparent) は、
 * Spring Boot が RestClient に適用する設定が、ヘッダーで引き継ぐ
 */
@Configuration
@EnableResilientMethods
@EnableConfigurationProperties(AnalysisClientProperties.class)
@ImportHttpServices(group = AnalysisClientConfig.GROUP_NAME, types = AnalysisApi.class)
public class AnalysisClientConfig {

    static final String GROUP_NAME = "analysis";

    /**
     * クライアントを作る前に設定を検証するため、引数で受け取る。値は使わない
     * <p>
     * 受け取らないとクライアントの作成が先に失敗し、どの設定が誤りか分からないことがある
     */
    AnalysisClientConfig(AnalysisClientProperties properties) {
    }
}
