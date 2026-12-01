package com.example.springeventsample.adapter.notification;

import com.example.springeventsample.adapter.notification.v1.NotificationServiceGrpc;
import com.example.springeventsample.adapter.notification.v1.SendNotificationRequest;
import com.example.springeventsample.adapter.notification.v1.SendNotificationResponse;
import io.grpc.Context;
import io.grpc.stub.StreamObserver;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * テスト用の通知サービス。受け取ったリクエストと期限の残り時間を記録する
 */
class FakeNotificationService extends NotificationServiceGrpc.NotificationServiceImplBase {

    final List<SendNotificationRequest> requests = new CopyOnWriteArrayList<>();

    final List<Long> remainingMillis = new CopyOnWriteArrayList<>();

    volatile Consumer<StreamObserver<SendNotificationResponse>> behavior = FakeNotificationService::succeed;

    @Override
    public void sendNotification(SendNotificationRequest request,
                                 StreamObserver<SendNotificationResponse> responseObserver) {
        var deadline = Context.current().getDeadline();
        remainingMillis.add(deadline == null ? -1 : deadline.timeRemaining(TimeUnit.MILLISECONDS));
        requests.add(request);
        behavior.accept(responseObserver);
    }

    static void succeed(StreamObserver<SendNotificationResponse> responseObserver) {
        responseObserver.onNext(SendNotificationResponse.getDefaultInstance());
        responseObserver.onCompleted();
    }
}
