package com.example.springeventsample.adapter.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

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
     * @param target    接続先 (host:port)
     * @param plaintext TLSを使わない場合は true。ローカル実行用
     * @param auth      認証方式
     * @param audience  IDトークンの対象 (接続先サービスのURL)。auth=google-id-token の場合は必須
     * @param deadline  1回の呼び出しの期限。接続先のコールドスタートを待てる長さにする
     */
    public record Grpc(
            @DefaultValue("localhost:8081") String target,
            @DefaultValue("false") boolean plaintext,
            @DefaultValue("none") AuthType auth,
            String audience,
            @DefaultValue("10s") Duration deadline
    ) {

        /**
         * 設定の誤りは起動時に検出する
         */
        void validate() {
            if (target.isBlank() || target.contains("://")) {
                throw new IllegalStateException(
                        "notification.grpc.target は host:port の形式で指定してください: '" + target + "'");
            }
            if (deadline.isZero() || deadline.isNegative()) {
                throw new IllegalStateException("notification.grpc.deadline は正の値を指定してください: " + deadline);
            }
            if (auth == AuthType.GOOGLE_ID_TOKEN) {
                if (plaintext) {
                    throw new IllegalStateException(
                            "notification.grpc.auth=google-id-token は notification.grpc.plaintext=true と併用できません");
                }
                if (audience == null || audience.isBlank()) {
                    throw new IllegalStateException(
                            "notification.grpc.auth=google-id-token の場合は notification.grpc.audience が必須です");
                }
            }
        }
    }
}
