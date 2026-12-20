package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.adapter.notification.v1.BatchSendNotificationsRequest;
import com.example.springeventsample.adapter.notification.v1.BatchSendNotificationsResponse;
import com.example.springeventsample.adapter.notification.v1.NotificationServiceGrpc;
import com.example.springeventsample.adapter.notification.v1.SendNotificationRequest;
import io.grpc.Context;
import io.grpc.stub.StreamObserver;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * テスト用の通知サービス。受け取ったリクエストと期限の残り時間を記録する
 * <p>
 * 送信側は BatchSendNotifications だけを使うため、SendNotification は実装しない (UNIMPLEMENTED を返す)
 */
public class FakeNotificationService extends NotificationServiceGrpc.NotificationServiceImplBase {

    // 呼び出しごとのリクエスト
    public final List<BatchSendNotificationsRequest> batches = new CopyOnWriteArrayList<>();

    // 受け取った通知。呼び出しをまたいで、受け取った順に並べる
    public final List<SendNotificationRequest> requests = new CopyOnWriteArrayList<>();

    final List<Long> remainingMillis = new CopyOnWriteArrayList<>();

    public volatile Consumer<StreamObserver<BatchSendNotificationsResponse>> behavior = FakeNotificationService::succeed;

    @Override
    public void batchSendNotifications(BatchSendNotificationsRequest request,
                                       StreamObserver<BatchSendNotificationsResponse> responseObserver) {
        var deadline = Context.current().getDeadline();
        remainingMillis.add(deadline == null ? -1 : deadline.timeRemaining(TimeUnit.MILLISECONDS));
        batches.add(request);
        requests.addAll(request.getRequestsList());
        behavior.accept(responseObserver);
    }

    public static void succeed(StreamObserver<BatchSendNotificationsResponse> responseObserver) {
        responseObserver.onNext(BatchSendNotificationsResponse.getDefaultInstance());
        responseObserver.onCompleted();
    }
}
