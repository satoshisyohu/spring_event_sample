package com.example.loan.adapter.notification;

import com.example.loan.notification.Notification;
import com.example.loan.notification.NotificationSender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 仮実装: 通知内容をログに出力する
 */
@Slf4j
@Component
public class LoggingNotificationSender implements NotificationSender {

    @Override
    public void send(Notification notification) {
        log.info("通知送信 notificationId={}, targetId={}, variables={}, occurredAt={}",
                notification.notificationId(), notification.targetId(),
                notification.variables(), notification.occurredAt());
    }
}
