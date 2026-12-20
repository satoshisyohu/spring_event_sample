package com.example.springeventsample.dto;

import com.example.springeventsample.domain.applicationform.ApplicationStatus;

/**
 * 申込みのレスポンス
 */
public record ApplicationFormResponseDto(
        Long applicationId,
        ApplicationStatus status
) {
}
