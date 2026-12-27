package com.example.springeventsample.service;

import com.example.springeventsample.domain.DomainEvent;
import com.example.springeventsample.domain.notification.Notification;
import com.example.springeventsample.domain.notification.NotificationPolicy;
import com.example.springeventsample.domain.notification.NotificationSender;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationEventListener {

    private final List<NotificationPolicy<?>> policies;

    private final NotificationSender notificationSender;

    /**
     * 更新が確定したイベントのみを、リクエストとは別のスレッドで通知する
     * <p>
     * 1つのイベントから作った通知は、まとめて1回で送る
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handle(@NotNull final DomainEvent event) {
        var notifications = policies.stream()
                .flatMap(policy -> evaluate(policy, event).stream())
                .toList();
        if (notifications.isEmpty()) {
            return;
        }
        try {
            notificationSender.send(notifications);
        } catch (RuntimeException e) {
            log.error("通知に失敗しました event={}, count={}",
                    event.getClass().getSimpleName(), notifications.size(), e);
        }
    }

    private Optional<Notification> evaluate(
            @NotNull final NotificationPolicy<?> policy,
            @NotNull final DomainEvent event) {
        try {
            return policy.evaluate(event);
        } catch (RuntimeException e) {
            // 1件の定義の失敗で、他の通知を止めない
            log.error("通知の作成に失敗しました policy={}, event={}",
                    policy.getClass().getSimpleName(), event.getClass().getSimpleName(), e);
            return Optional.empty();
        }
    }
}
