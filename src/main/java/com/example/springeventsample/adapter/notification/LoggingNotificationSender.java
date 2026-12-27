package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.domain.notification.Notification;
import com.example.springeventsample.domain.notification.NotificationSender;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 仮実装: 通知内容をログに出力する。notification.sender を指定しない場合に使う
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "notification.sender", havingValue = "logging", matchIfMissing = true)
public class LoggingNotificationSender implements NotificationSender {

    @Override
    public void send(@NotNull final List<Notification> notifications) {
        notifications.forEach(notification ->
                log.info("通知送信 notificationId={}, targetId={}, variables={}, occurredAt={}",
                        notification.notificationId(), notification.targetId(),
                        notification.variables(), notification.occurredAt()));
    }
}
