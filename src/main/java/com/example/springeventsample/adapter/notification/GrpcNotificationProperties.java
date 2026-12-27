package com.example.springeventsample.adapter.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * gRPCで通知を送る場合の設定
 * <p>
 * 接続先とTLSは、Spring Boot のチャネルの設定 (spring.grpc.client.channel.notification) で指定する
 *
 * @param auth     認証方式
 * @param audience IDトークンの対象 (接続先サービスのURL)。auth=google-id-token の場合は必須
 * @param deadline 1回の呼び出しの期限。停止時に非同期の処理を待つ時間 (6秒) より短くする
 */
@ConfigurationProperties("notification.grpc")
public record GrpcNotificationProperties(
        @DefaultValue("none") AuthType auth,
        String audience,
        @DefaultValue("5s") Duration deadline
) {

    public enum AuthType {
        NONE,
        // Cloud Run のサービス間認証
        GOOGLE_ID_TOKEN
    }
}
