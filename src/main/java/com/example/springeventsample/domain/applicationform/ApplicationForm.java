package com.example.springeventsample.domain.applicationform;

import java.time.LocalDateTime;

/**
 * 登録済みの申込み。別スレッドのリスナーにも渡すため、不変にする
 *
 * @param id        採番後の申込みID
 * @param status    申込みステータス
 * @param appliedAt 申込み日時
 * @param updatedAt 更新日時
 */
public record ApplicationForm(
        Long id,
        ApplicationStatus status,
        LocalDateTime appliedAt,
        LocalDateTime updatedAt
) {
}
