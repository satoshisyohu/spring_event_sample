package com.example.springeventsample.dto;

import com.example.springeventsample.domain.applicationform.ApplicationStatus;

import java.time.LocalDateTime;

/**
 * 申込みの取得のレスポンス
 *
 * @param applicationId 申込みID
 * @param status        申込みステータス
 * @param appliedAt     申込み日時
 */
public record ApplicationFormDetailResponseDto(
        Long applicationId,
        ApplicationStatus status,
        LocalDateTime appliedAt
) {
}
