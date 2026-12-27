package com.example.springeventsample.domain.applicationform;

import com.example.springeventsample.domain.BusinessException;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;

/**
 * 指定したIDの申込みがない
 */
@Getter
public class ApplicationFormNotFoundException extends BusinessException {

    public static final String ERROR_CODE = "APPLICATION_FORM_NOT_FOUND";

    private final Long applicationId;

    public ApplicationFormNotFoundException(@NotNull final Long applicationId) {
        super(ERROR_CODE, "申込みが見つかりません");
        this.applicationId = applicationId;
    }
}
