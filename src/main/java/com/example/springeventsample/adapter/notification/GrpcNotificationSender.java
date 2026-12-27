package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.adapter.notification.v1.BatchSendNotificationsRequest;
import com.example.springeventsample.adapter.notification.v1.NotificationServiceGrpc;
import com.example.springeventsample.adapter.notification.v1.SendNotificationRequest;
import com.example.springeventsample.domain.notification.Notification;
import com.example.springeventsample.domain.notification.NotificationSender;
import com.google.protobuf.Timestamp;
import io.grpc.ManagedChannel;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 通知サービスにgRPCで通知を送る。複数の通知は BatchSendNotifications でまとめて送る
 * <p>
 * 失敗した場合は {@link io.grpc.StatusRuntimeException} を送出する。再送はしない
 */
@Slf4j
@RequiredArgsConstructor
public class GrpcNotificationSender implements NotificationSender, AutoCloseable {

    /**
     * 1回の呼び出しで送る件数の上限。notification-service の MaxBatchSize と合わせる
     */
    static final int MAX_BATCH_SIZE = 100;

    // 停止時に実行中の呼び出しを待つ時間
    private static final Duration CHANNEL_SHUTDOWN_TIMEOUT = Duration.ofSeconds(1);

    private final NotificationServiceGrpc.NotificationServiceBlockingStub stub;

    private final Duration deadline;

    /**
     * 上限の件数ごとに分けて送る。一部の呼び出しが失敗しても残りは送り、最初の失敗を送出する
     */
    @Override
    public void send(@NotNull final List<Notification> notifications) {
        RuntimeException failure = null;
        for (int from = 0; from < notifications.size(); from += MAX_BATCH_SIZE) {
            var batch = notifications.subList(from, Math.min(from + MAX_BATCH_SIZE, notifications.size()));
            try {
                sendBatch(batch);
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private void sendBatch(@NotNull final List<Notification> batch) {
        var request = BatchSendNotificationsRequest.newBuilder();
        batch.forEach(notification -> request.addRequests(toRequest(notification)));

        // 期限は呼び出しのたびに設定する
        stub.withDeadlineAfter(deadline.toNanos(), TimeUnit.NANOSECONDS)
                .batchSendNotifications(request.build());

        batch.forEach(notification -> log.info("通知送信 notificationId={}, targetId={}",
                notification.notificationId(), notification.targetId()));
    }

    private static SendNotificationRequest toRequest(@NotNull final Notification notification) {
        return SendNotificationRequest.newBuilder()
                .setNotificationId(notification.notificationId().name())
                .setTargetId(notification.targetId())
                .putAllVariables(notification.variables())
                .setOccurredAt(toTimestamp(notification.occurredAt()))
                .build();
    }

    // occurredAt は LocalDateTime.now() で作るため、システムのタイムゾーンで変換する
    private static Timestamp toTimestamp(@NotNull final LocalDateTime dateTime) {
        var instant = dateTime.atZone(ZoneId.systemDefault()).toInstant();
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }

    /**
     * チャネルを閉じる
     * <p>
     * チャネルは Spring gRPC も停止時に閉じるが、実行中の呼び出しを最大30秒待つ。
     * Cloud Run の停止猶予 (10秒) に収めるため、先に短い待ち時間で閉じる
     */
    @Override
    public void close() {
        if (!(stub.getChannel() instanceof ManagedChannel channel)) {
            return;
        }
        channel.shutdown();
        try {
            if (!channel.awaitTermination(CHANNEL_SHUTDOWN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("実行中の通知を打ち切ってgRPCチャネルを閉じます");
                channel.shutdownNow();
            }
        } catch (InterruptedException e) {
            channel.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
