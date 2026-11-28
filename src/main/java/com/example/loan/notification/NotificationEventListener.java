package com.example.loan.notification;

import com.example.loan.adapter.notification.NotificationSender;
import com.example.loan.event.DomainEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationEventListener {

    private final List<NotificationPolicy<?>> policies;

    private final NotificationSender notificationSender;

    /**
     * 更新が確定したイベントのみを、リクエストとは別のスレッドで通知する
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handle(DomainEvent event) {
        policies.forEach(policy -> notify(policy, event));
    }

    private void notify(NotificationPolicy<?> policy, DomainEvent event) {
        try {
            policy.evaluate(event).ifPresent(notificationSender::send);
        } catch (RuntimeException e) {
            // 1件の失敗で他の通知を止めない
            log.error("通知に失敗しました policy={}, event={}",
                    policy.getClass().getSimpleName(), event.getClass().getSimpleName(), e);
        }
    }
}
