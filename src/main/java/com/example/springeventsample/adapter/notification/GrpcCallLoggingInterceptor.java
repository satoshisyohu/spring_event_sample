package com.example.springeventsample.adapter.notification;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall.SimpleForwardingClientCall;
import io.grpc.ForwardingClientCallListener.SimpleForwardingClientCallListener;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Status;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;

/**
 * gRPCの呼び出しごとに、メソッド、ステータス、所要時間をログに出力する
 * <p>
 * ヘッダーとメッセージには認証情報や個人情報が含まれる可能性があるため、出力しない
 */
@Slf4j
class GrpcCallLoggingInterceptor implements ClientInterceptor {

    @Override
    public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(
            @NotNull final MethodDescriptor<ReqT, RespT> method,
            @NotNull final CallOptions callOptions,
            @NotNull final Channel next) {
        return new SimpleForwardingClientCall<>(next.newCall(method, callOptions)) {
            @Override
            public void start(@NotNull final Listener<RespT> responseListener, @NotNull final Metadata headers) {
                var startedAt = System.nanoTime();
                super.start(new SimpleForwardingClientCallListener<>(responseListener) {
                    @Override
                    public void onClose(@NotNull final Status status, @NotNull final Metadata trailers) {
                        log.info("gRPC呼び出し method={}, status={}, elapsedMillis={}",
                                method.getFullMethodName(), status.getCode(),
                                Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
                        super.onClose(status, trailers);
                    }
                }, headers);
            }
        };
    }
}
