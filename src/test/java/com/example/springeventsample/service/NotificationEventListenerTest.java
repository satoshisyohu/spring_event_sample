package com.example.springeventsample.service;

import com.example.springeventsample.domain.DomainEvent;
import com.example.springeventsample.domain.notification.Notification;
import com.example.springeventsample.domain.notification.NotificationId;
import com.example.springeventsample.domain.notification.NotificationPolicy;
import com.example.springeventsample.domain.notification.NotificationSender;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class NotificationEventListenerTest {

    private record TargetEvent() implements DomainEvent {
    }

    private record OtherEvent() implements DomainEvent {
    }

    // 送信の呼び出しごとの通知
    private final List<List<Notification>> sent = new ArrayList<>();

    private NotificationSender sender = sent::add;

    @Test
    void 同じイベントの定義が複数あれば1回の送信でまとめて通知する() {
        listener(policy(() -> Optional.of(notification("1"))), policy(() -> Optional.of(notification("2"))))
                .handle(new TargetEvent());

        assertEquals(List.of(List.of(notification("1"), notification("2"))), sent);
    }

    @Test
    void 定義が空を返した場合は通知しない() {
        listener(policy(Optional::empty)).handle(new TargetEvent());

        assertEquals(List.of(), sent);
    }

    @Test
    void 対象外のイベントは通知しない() {
        listener(policy(() -> Optional.of(notification("1")))).handle(new OtherEvent());

        assertEquals(List.of(), sent);
    }

    @Test
    void 一部の定義が失敗しても残りは通知する() {
        listener(policy(() -> {
            throw new IllegalStateException("テスト用の失敗");
        }), policy(() -> Optional.of(notification("2"))))
                .handle(new TargetEvent());

        assertEquals(List.of(List.of(notification("2"))), sent);
    }

    @Test
    void 送信に失敗しても例外を送出しない() {
        sender = notifications -> {
            throw new IllegalStateException("テスト用の送信失敗");
        };

        assertDoesNotThrow(() -> listener(policy(() -> Optional.of(notification("1")))).handle(new TargetEvent()));
    }

    private NotificationEventListener listener(NotificationPolicy<?>... policies) {
        return new NotificationEventListener(List.of(policies), sender);
    }

    private static NotificationPolicy<TargetEvent> policy(Supplier<Optional<Notification>> result) {
        return new NotificationPolicy<>() {
            @Override
            public Class<TargetEvent> eventClass() {
                return TargetEvent.class;
            }

            @Override
            public Optional<Notification> toNotification(TargetEvent event) {
                return result.get();
            }
        };
    }

    private static Notification notification(String targetId) {
        return new Notification(NotificationId.APPLICATION_ACCEPTED, targetId, Map.of(),
                LocalDateTime.of(2026, 1, 1, 0, 0));
    }
}
