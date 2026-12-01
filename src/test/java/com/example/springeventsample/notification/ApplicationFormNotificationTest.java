package com.example.springeventsample.notification;

import com.example.springeventsample.adapter.grpc.CustomerQuery;
import com.example.springeventsample.adapter.repository.ApplicationFormRepository;
import com.example.springeventsample.dto.Customer;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import com.example.springeventsample.service.ApplicationFormService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

@SpringBootTest
class ApplicationFormNotificationTest {

    @Autowired
    private ApplicationFormService service;

    @Autowired
    private ApplicationFormRepository repository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoSpyBean
    private CustomerQuery customerQuery;

    @MockitoSpyBean
    private NotificationSender notificationSender;

    @ParameterizedTest
    @CsvSource({"ACTIVE, APPLICATION_ACCEPTED", "SUSPENDED, APPLICATION_REJECTED"})
    void 判定結果に応じた通知を送る(String customerStatus, NotificationId expected) {
        doReturn(new Customer(customerStatus)).when(customerQuery).findCustomer();

        var response = service.apply();

        var appliedAt = repository.findById(response.getApplicationId()).orElseThrow().getAppliedAt();
        verify(notificationSender, timeout(3000)).send(argThat(notification ->
                matches(notification, response)
                        && notification.notificationId() == expected
                        // DBは日時の精度がマイクロ秒に丸められるため、丸め誤差を許容する
                        && Duration.between(appliedAt, LocalDateTime.parse(notification.variables().get("appliedAt")))
                        .abs().compareTo(Duration.ofNanos(1000)) <= 0));
    }

    @Test
    void 通知はコミット後に別スレッドで行い呼び出し元を待たせない() throws Exception {
        var release = new CountDownLatch(1);
        var sendingThread = new CompletableFuture<String>();
        var committed = new CompletableFuture<Boolean>();
        doAnswer(invocation -> {
            Notification notification = invocation.getArgument(0);
            // 別スレッドから参照できればコミット済み
            committed.complete(repository.existsById(Long.valueOf(notification.targetId())));
            sendingThread.complete(Thread.currentThread().getName());
            release.await(10, TimeUnit.SECONDS);
            return null;
        }).when(notificationSender).send(argThat(notification -> true));

        try {
            // 通知がブロックされていても申込み処理は完了する
            CompletableFuture.supplyAsync(service::apply).get(3, TimeUnit.SECONDS);

            assertNotEquals(Thread.currentThread().getName(), sendingThread.get(3, TimeUnit.SECONDS));
            assertTrue(sendingThread.get().startsWith("task-"), sendingThread.get());
            assertTrue(committed.get(3, TimeUnit.SECONDS));
        } finally {
            release.countDown();
        }
    }

    @Test
    void ロールバックした場合は通知しない() {
        var response = transactionTemplate.execute(tx -> {
            var result = service.apply();
            tx.setRollbackOnly();
            return result;
        });

        verify(notificationSender, after(500).never()).send(argThat(notification -> matches(notification, response)));
    }

    @Test
    void 通知に失敗しても申込みの登録は成功する() {
        doThrow(new IllegalStateException("テスト用の通知失敗")).when(notificationSender).send(argThat(notification -> true));

        var response = service.apply();

        verify(notificationSender, timeout(3000)).send(argThat(notification -> matches(notification, response)));
        assertTrue(repository.existsById(response.getApplicationId()));
    }

    private static boolean matches(Notification notification, ApplicationFormResponseDto response) {
        return notification != null && notification.targetId().equals(String.valueOf(response.getApplicationId()));
    }
}
