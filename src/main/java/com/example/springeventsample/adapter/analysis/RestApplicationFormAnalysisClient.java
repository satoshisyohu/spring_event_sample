package com.example.springeventsample.adapter.analysis;

import com.example.springeventsample.adapter.analysis.AnalysisApi.AnalysisRequest;
import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.service.ApplicationFormAnalysisClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.time.ZoneId;

/**
 * 申込みを分析サービスのリクエストに変換し、RESTで依頼する
 * <p>
 * 一時的な失敗 (503、504、接続の失敗、タイムアウト) の場合だけ、
 * 最大2回 (初回を含めて3回まで) 再送する。
 * 504とタイムアウトは、分析サービスが受け付け済みのことがある。
 * 同じ applicationId の依頼が複数回届いても、分析サービスが1件として扱うことを前提にする
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestApplicationFormAnalysisClient implements ApplicationFormAnalysisClient {

    private final AnalysisApi analysisApi;

    // ResourceAccessException は、接続の失敗とタイムアウト。
    // timeout は再送を始めてよい期限で、実行中の呼び出しは中断しない
    @Override
    @Retryable(
            includes = {
                    HttpServerErrorException.ServiceUnavailable.class,
                    HttpServerErrorException.GatewayTimeout.class,
                    ResourceAccessException.class
            },
            maxRetries = 2,
            delay = 500,
            timeout = 30_000)
    public void requestAnalysis(ApplicationForm applicationForm) {
        analysisApi.requestAnalysis(toRequest(applicationForm));

        log.info("分析依頼 applicationId={}", applicationForm.id());
    }

    private static AnalysisRequest toRequest(ApplicationForm applicationForm) {
        return new AnalysisRequest(
                applicationForm.id(),
                applicationForm.status().name(),
                // appliedAt は LocalDateTime.now() で作るため、システムのタイムゾーンで変換する
                applicationForm.appliedAt().atZone(ZoneId.systemDefault()).toInstant());
    }
}
