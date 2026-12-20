package com.example.springeventsample.adapter.analysis;

import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.URL;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * 分析サービスへの接続の設定を、起動時に検証する
 * <p>
 * 検証だけに使う。接続に使う値は、Spring Boot が同じプロパティから別に読み取る。
 * {@code @DefaultValue} を指定しても接続には反映されないため、既定値は application.yml に書く
 *
 * @param baseUrl        接続先のURL。http:// または https:// で始める
 * @param connectTimeout 接続のタイムアウト
 * @param readTimeout    応答のタイムアウト
 */
@Validated
@ConfigurationProperties("spring.http.serviceclient." + AnalysisClientConfig.GROUP_NAME)
record AnalysisClientProperties(
        @NotNull @URL(regexp = "https?://[^/].*") String baseUrl,
        @NotNull @DurationMin(millis = 1) Duration connectTimeout,
        @NotNull @DurationMin(millis = 1) Duration readTimeout
) {
}
