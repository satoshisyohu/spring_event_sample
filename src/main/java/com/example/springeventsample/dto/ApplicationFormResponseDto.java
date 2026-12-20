package com.example.springeventsample.dto;

import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class ApplicationFormResponseDto extends ErrorBaseDto {
    private Long applicationId;
    private ApplicationStatus status;
}
