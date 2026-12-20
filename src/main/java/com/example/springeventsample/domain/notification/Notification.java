package com.example.springeventsample.domain.notification;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 送付する通知の内容
 *
 * @param notificationId 通知ID
 * @param targetId       通知対象のID
 * @param variables      通知ごとの可変文言
 * @param occurredAt     発生日時
 */
public record Notification(
        NotificationId notificationId,
        String targetId,
        Map<String, String> variables,
        LocalDateTime occurredAt
) {
    public Notification {
        variables = Map.copyOf(variables);
    }
}
