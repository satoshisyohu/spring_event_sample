package com.example.springeventsample.service;

import com.example.springeventsample.domain.applicationform.ApplicationFormUpdatedEvent;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class ApplicationFormAnalysisListener {

    private final ApplicationFormAnalysisClient analysisClient;

    /**
     * 登録が確定した申込みの分析を、リクエストとは別のスレッドで依頼する
     * <p>
     * 適格判定がNGの申込みも対象にする。依頼に失敗しても、申込みと通知には影響させない
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handle(@NotNull final ApplicationFormUpdatedEvent event) {
        var applicationForm = event.applicationForm();
        try {
            analysisClient.requestAnalysis(applicationForm);
        } catch (RuntimeException e) {
            log.error("分析の依頼に失敗しました applicationId={}", applicationForm.id(), e);
        }
    }
}
