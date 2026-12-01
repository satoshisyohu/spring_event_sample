package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.adapter.notification.v1.NotificationServiceGrpc;
import com.example.springeventsample.adapter.notification.v1.SendNotificationRequest;
import com.example.springeventsample.notification.Notification;
import com.example.springeventsample.notification.NotificationSender;
import com.google.protobuf.Timestamp;
import io.grpc.ManagedChannel;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;

/**
 * 通知サービスにgRPCで通知を送る
 * <p>
 * 失敗した場合は {@link io.grpc.StatusRuntimeException} を送出する。再送はしない
 */
@Slf4j
public class GrpcNotificationSender implements NotificationSender, AutoCloseable {

    // 停止時に実行中の呼び出しを待つ時間
    private static final Duration CHANNEL_SHUTDOWN_TIMEOUT = Duration.ofSeconds(1);

    private final ManagedChannel channel;

    private final NotificationServiceGrpc.NotificationServiceBlockingStub stub;

    private final Duration deadline;

    GrpcNotificationSender(ManagedChannel channel, Duration deadline) {
        this.channel = channel;
        this.stub = NotificationServiceGrpc.newBlockingStub(channel);
        this.deadline = deadline;
    }

    @Override
    public void send(Notification notification) {
        var request = SendNotificationRequest.newBuilder()
                .setNotificationId(notification.notificationId().name())
                .setTargetId(notification.targetId())
                .putAllVariables(notification.variables())
                .setOccurredAt(toTimestamp(notification.occurredAt()))
                .build();

        // 期限は呼び出しのたびに設定する
        stub.withDeadlineAfter(deadline.toNanos(), TimeUnit.NANOSECONDS)
                .sendNotification(request);

        log.info("通知送信 notificationId={}, targetId={}", notification.notificationId(), notification.targetId());
    }

    // occurredAt は LocalDateTime.now() で作るため、システムのタイムゾーンで変換する
    private static Timestamp toTimestamp(LocalDateTime dateTime) {
        var instant = dateTime.atZone(ZoneId.systemDefault()).toInstant();
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }

    @Override
    public void close() {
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
