package com.example.loan.dto;

import com.example.loan.code.ApplicationStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class ApplicationFormResponseDto extends ErrorBaseDto {
    private Long applicationId;
    private ApplicationStatus status;
}
