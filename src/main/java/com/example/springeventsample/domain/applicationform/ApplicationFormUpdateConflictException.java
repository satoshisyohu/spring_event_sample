package com.example.springeventsample.domain.applicationform;

import com.example.springeventsample.domain.BusinessException;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;

/**
 * 同じ申込みが同時に更新された
 */
@Getter
public class ApplicationFormUpdateConflictException extends BusinessException {

    public static final String ERROR_CODE = "APPLICATION_FORM_UPDATE_CONFLICT";

    private final Long applicationId;

    public ApplicationFormUpdateConflictException(
            @NotNull final Long applicationId,
            @NotNull final Throwable cause) {
        super(ERROR_CODE, "申込みが同時に更新されました", cause);
        this.applicationId = applicationId;
    }
}
