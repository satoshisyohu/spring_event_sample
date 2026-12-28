package com.example.springeventsample.domain;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;

/**
 * 業務の例外の共通の親クラス
 * <p>
 * HTTP のステータスは知らない。ステータスへの変換は、controller の ApiExceptionHandler で行う
 */
@Getter
public abstract class BusinessException extends RuntimeException {

    /**
     * エラーの種類。呼び出し元は、文言ではなくこの値で処理を分ける
     */
    private final String errorCode;

    protected BusinessException(@NotNull final String errorCode, @NotNull final String message) {
        super(message);
        this.errorCode = errorCode;
    }

    protected BusinessException(
            @NotNull final String errorCode,
            @NotNull final String message,
            @NotNull final Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }
}
