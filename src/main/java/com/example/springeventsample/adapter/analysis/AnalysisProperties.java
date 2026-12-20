package com.example.springeventsample.adapter.analysis;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.Duration;

/**
 * 分析サービスへの接続の設定。設定の誤りは起動時に検出する
 * <p>
 * タイムアウトの合計は、停止時に非同期の処理を待つ時間
 * (spring.task.execution.shutdown.await-termination-period) より短くする。
 * 再送を含めると待つ時間を超えることがあり、停止中に超えた依頼は失われる
 *
 * @param baseUrl        接続先のURL
 * @param connectTimeout 接続のタイムアウト
 * @param readTimeout    応答のタイムアウト
 */
@ConfigurationProperties("analysis")
public record AnalysisProperties(
        URI baseUrl,
        @DefaultValue("1s") Duration connectTimeout,
        @DefaultValue("3s") Duration readTimeout
) {

    public AnalysisProperties {
        if (baseUrl == null || baseUrl.getHost() == null
                || !("http".equals(baseUrl.getScheme()) || "https".equals(baseUrl.getScheme()))) {
            throw new IllegalArgumentException(
                    "analysis.base-url は http:// または https:// で始まるURLを指定してください: " + baseUrl);
        }
        requirePositive("analysis.connect-timeout", connectTimeout);
        requirePositive("analysis.read-timeout", readTimeout);
    }

    private static void requirePositive(String name, Duration value) {
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " は正の値を指定してください: " + value);
        }
    }
}
