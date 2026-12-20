package com.example.springeventsample.adapter.analysis;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;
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
@ImportHttpServices(group = "analysis", types = AnalysisApi.class)
public class AnalysisClientConfig {
}
