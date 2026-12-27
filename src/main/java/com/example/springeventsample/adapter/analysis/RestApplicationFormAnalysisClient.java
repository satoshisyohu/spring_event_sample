package com.example.springeventsample.adapter.analysis;

import com.example.springeventsample.adapter.analysis.AnalysisApi.AnalysisRequest;
import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.service.ApplicationFormAnalysisClient;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.ZoneId;

/**
 * 申込みを分析サービスのリクエストに変換し、RESTで依頼する。一時的な失敗の再送は {@link AnalysisApi} が行う
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RestApplicationFormAnalysisClient implements ApplicationFormAnalysisClient {

    private final AnalysisApi analysisApi;

    @Override
    public void requestAnalysis(@NotNull final ApplicationForm applicationForm) {
        analysisApi.requestAnalysis(toRequest(applicationForm));

        log.info("分析依頼 applicationId={}", applicationForm.id());
    }

    private static AnalysisRequest toRequest(@NotNull final ApplicationForm applicationForm) {
        return new AnalysisRequest(
                applicationForm.id(),
                applicationForm.status().name(),
                // appliedAt は LocalDateTime.now() で作るため、システムのタイムゾーンで変換する
                applicationForm.appliedAt().atZone(ZoneId.systemDefault()).toInstant());
    }
}
