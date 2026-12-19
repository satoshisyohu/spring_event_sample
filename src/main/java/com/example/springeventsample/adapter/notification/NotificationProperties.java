package com.example.springeventsample.adapter.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.grpc.autoconfigure.client.GrpcClientProperties;
import org.springframework.grpc.client.NegotiationType;

import java.time.Duration;

/**
 * 通知の送信方法の設定
 *
 * @param sender 送信方法
 * @param grpc   gRPCで送信する場合の設定。sender=grpc の場合のみ使う
 */
@ConfigurationProperties("notification")
public record NotificationProperties(
        @DefaultValue("logging") SenderType sender,
        @DefaultValue Grpc grpc
) {

    /**
     * 通知サービスに接続するチャネルの名前。{@code @ImportGrpcClients} の target に指定する
     */
    public static final String CHANNEL_NAME = "notification";

    private static final String CHANNEL_PROPERTY = "spring.grpc.client.channels." + CHANNEL_NAME;

    public enum SenderType {
        LOGGING,
        GRPC
    }

    public enum AuthType {
        NONE,
        // Cloud Run のサービス間認証
        GOOGLE_ID_TOKEN
    }

    /**
     * 接続先とTLSは、Spring gRPC のチャネルの設定 (spring.grpc.client.channels.notification) で指定する
     *
     * @param auth     認証方式
     * @param audience IDトークンの対象 (接続先サービスのURL)。auth=google-id-token の場合は必須
     * @param deadline 1回の呼び出しの期限。接続先のコールドスタートを待てる長さにする
     */
    public record Grpc(
            @DefaultValue("none") AuthType auth,
            String audience,
            @DefaultValue("10s") Duration deadline
    ) {

        /**
         * 設定の誤りは起動時に検出する
         */
        void validate(GrpcClientProperties.ChannelConfig channel) {
            var address = channel.getAddress();
            if (address.isBlank() || address.startsWith("http://") || address.startsWith("https://")) {
                throw new IllegalStateException(
                        CHANNEL_PROPERTY + ".address は host:port の形式で指定してください: '" + address + "'");
            }
            if (deadline.isZero() || deadline.isNegative()) {
                throw new IllegalStateException("notification.grpc.deadline は正の値を指定してください: " + deadline);
            }
            if (auth == AuthType.GOOGLE_ID_TOKEN) {
                if (!usesTls(channel)) {
                    throw new IllegalStateException("notification.grpc.auth=google-id-token の場合は TLS が必要です。"
                            + CHANNEL_PROPERTY + ".negotiation-type=tls を指定してください");
                }
                if (audience == null || audience.isBlank()) {
                    throw new IllegalStateException(
                            "notification.grpc.auth=google-id-token の場合は notification.grpc.audience が必須です");
                }
            }
        }

        // Spring gRPC は、SSL バンドルを使わずに negotiation-type=plaintext の場合だけ、TLS を使わない
        static boolean usesTls(GrpcClientProperties.ChannelConfig channel) {
            return channel.getSsl().isEnabled() || channel.getNegotiationType() != NegotiationType.PLAINTEXT;
        }
    }
}
