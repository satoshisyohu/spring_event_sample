package com.example.springeventsample.service;

import com.example.springeventsample.adapter.repository.ApplicationFormJpaRepository;
import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import com.example.springeventsample.domain.customer.Customer;
import com.example.springeventsample.domain.notification.NotificationSender;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

@SpringBootTest
class ApplicationFormAnalysisTest {

    @Autowired
    private ApplicationFormService service;

    @Autowired
    private ApplicationFormJpaRepository repository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoSpyBean
    private CustomerQuery customerQuery;

    @MockitoBean
    private ApplicationFormAnalysisClient analysisClient;

    @MockitoSpyBean
    private NotificationSender notificationSender;

    @ParameterizedTest
    @CsvSource({"ACTIVE, APPLIED", "SUSPENDED, REJECTED"})
    void 判定結果によらず登録した申込みの分析を依頼する(String customerStatus, ApplicationStatus expected) {
        doReturn(new Customer(customerStatus)).when(customerQuery).findCustomer();

        var response = service.apply();

        verify(analysisClient, timeout(3000)).requestAnalysis(argThat(applicationForm ->
                matches(applicationForm, response) && applicationForm.status() == expected));
    }

    @Test
    void 依頼はコミット後に別スレッドで行い呼び出し元を待たせない() throws Exception {
        var release = new CountDownLatch(1);
        var requestingThread = new CompletableFuture<String>();
        var committed = new CompletableFuture<Boolean>();
        doAnswer(invocation -> {
            ApplicationForm applicationForm = invocation.getArgument(0);
            // 別スレッドから参照できればコミット済み
            committed.complete(repository.existsById(applicationForm.id()));
            requestingThread.complete(Thread.currentThread().getName());
            release.await(10, TimeUnit.SECONDS);
            return null;
        }).when(analysisClient).requestAnalysis(any());

        try {
            // 依頼がブロックされていても申込み処理は完了する
            CompletableFuture.supplyAsync(service::apply).get(3, TimeUnit.SECONDS);

            assertTrue(requestingThread.get(3, TimeUnit.SECONDS).startsWith("task-"), requestingThread.get());
            assertTrue(committed.get(3, TimeUnit.SECONDS));
        } finally {
            release.countDown();
        }
    }

    @Test
    void ロールバックした場合は依頼しない() {
        var response = transactionTemplate.execute(tx -> {
            var result = service.apply();
            tx.setRollbackOnly();
            return result;
        });

        verify(analysisClient, after(500).never())
                .requestAnalysis(argThat(applicationForm -> matches(applicationForm, response)));
    }

    @Test
    void 依頼に失敗しても申込みの登録と通知は成功する() {
        doThrow(new IllegalStateException("テスト用の依頼失敗")).when(analysisClient).requestAnalysis(any());

        var response = service.apply();

        verify(analysisClient, timeout(3000))
                .requestAnalysis(argThat(applicationForm -> matches(applicationForm, response)));
        verify(notificationSender, timeout(3000)).send(argThat(notifications -> notifications != null
                && notifications.get(0).targetId().equals(String.valueOf(response.applicationId()))));
        assertTrue(repository.existsById(response.applicationId()));
    }

    private static boolean matches(ApplicationForm applicationForm, ApplicationFormResponseDto response) {
        return applicationForm != null && applicationForm.id().equals(response.applicationId());
    }
}
