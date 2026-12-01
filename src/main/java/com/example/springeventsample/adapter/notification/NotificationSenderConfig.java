package com.example.springeventsample.adapter.notification;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 送信方法によらず設定を読み込み、不正な値は起動時にエラーにする
 */
@Configuration
@EnableConfigurationProperties(NotificationProperties.class)
public class NotificationSenderConfig {

    // 先に読み込むことで、送信用のBeanが見つからないというエラーより前に、設定値の誤りを報告する
    NotificationSenderConfig(NotificationProperties properties) {
    }
}
