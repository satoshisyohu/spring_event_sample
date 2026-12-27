package com.example.springeventsample.domain.notification;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 通知を送る
 */
public interface NotificationSender {

    /**
     * 通知をまとめて送る。空の場合は何もしない
     * <p>
     * 失敗した場合は例外を送出する。1回で送れる件数を超える場合、実装は複数回に分けて送ってよい。
     * 分けて送った場合、送信に成功した分は、例外を送出しても取り消さない
     */
    void send(@NotNull List<Notification> notifications);
}
