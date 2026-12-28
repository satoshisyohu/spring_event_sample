package com.example.springeventsample.domain.applicationform;

import com.example.springeventsample.domain.BusinessException;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;

/**
 * 取り消せない状態の申込み。取り消せるのは APPLIED の申込みだけ
 */
@Getter
public class ApplicationFormNotCancellableException extends BusinessException {

    public static final String ERROR_CODE = "APPLICATION_FORM_NOT_CANCELLABLE";

    private final Long applicationId;

    private final ApplicationStatus status;

    public ApplicationFormNotCancellableException(
            @NotNull final Long applicationId,
            @NotNull final ApplicationStatus status) {
        super(ERROR_CODE, "取り消せない状態の申込みです");
        this.applicationId = applicationId;
        this.status = status;
    }
}
