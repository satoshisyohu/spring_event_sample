package com.example.springeventsample.adapter.analysis;

import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.time.Instant;

/**
 * 分析サービスのAPI。実装は Spring が作る ({@link AnalysisClientConfig})
 * <p>
 * 2xx 以外の応答とタイムアウトは {@link org.springframework.web.client.RestClientException} を送出する
 */
@HttpExchange("/application-analyses")
interface AnalysisApi {

    @PostExchange
    void requestAnalysis(@RequestBody AnalysisRequest request);

    record AnalysisRequest(
            Long applicationId,
            String status,
            Instant appliedAt
    ) {
    }
}
