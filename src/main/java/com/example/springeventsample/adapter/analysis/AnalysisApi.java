package com.example.springeventsample.adapter.analysis;

import org.springframework.resilience.annotation.Retryable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/**
 * 分析サービスのAPI。実装は Spring が作る ({@link AnalysisClientConfig})
 * <p>
 * 2xx 以外の応答とタイムアウトは {@link org.springframework.web.client.RestClientException} を送出する。
 * 一時的な失敗 (503、504、接続の失敗、タイムアウト) の場合だけ、
 * 最大2回 (初回を含めて3回まで) 再送する。
 * 504とタイムアウトは、分析サービスが受け付け済みのことがある。
 * 同じ applicationId の依頼が複数回届いても、分析サービスが1件として扱うことを前提にする
 */
@HttpExchange("/application-analyses")
interface AnalysisApi {

    // ResourceAccessException は、接続の失敗とタイムアウト。
    // 間隔は約0.5秒、約1秒と広げ、同時に再送しないようにばらつきを加える。
    // timeout は再送を始めてよい期限で、実行中の呼び出しは中断しない
    @PostExchange
    @Retryable(
            includes = {
                    HttpServerErrorException.ServiceUnavailable.class,
                    HttpServerErrorException.GatewayTimeout.class,
                    ResourceAccessException.class
            },
            maxRetries = 2,
            delay = 500,
            multiplier = 2,
            jitter = 100,
            timeout = 30_000)
    void requestAnalysis(@NotNull final @RequestBody AnalysisRequest request);

    record AnalysisRequest(
            Long applicationId,
            String status,
            Instant appliedAt
    ) {
    }
}
