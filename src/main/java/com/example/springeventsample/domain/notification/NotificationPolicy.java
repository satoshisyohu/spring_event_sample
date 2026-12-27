package com.example.springeventsample.domain.notification;

import com.example.springeventsample.domain.DomainEvent;
import jakarta.validation.constraints.NotNull;

import java.util.Optional;

/**
 * どのイベントをどの通知にするかを定義する。1つの定義につき通知は最大1件
 * <p>
 * Beanとして登録すると適用される
 */
public interface NotificationPolicy<E extends DomainEvent> {

    // 対象のイベント
    Class<E> eventClass();

    // 通知しない場合は空を返す
    Optional<Notification> toNotification(@NotNull E event);

    // 対象外のイベントは通知しない
    default Optional<Notification> evaluate(@NotNull final DomainEvent event) {
        return eventClass().isInstance(event)
                ? toNotification(eventClass().cast(event))
                : Optional.empty();
    }
}
