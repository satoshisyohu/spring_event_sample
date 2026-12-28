package com.example.springeventsample.controller;

import com.example.springeventsample.domain.applicationform.ApplicationFormNotCancellableException;
import com.example.springeventsample.domain.applicationform.ApplicationFormNotFoundException;
import com.example.springeventsample.domain.applicationform.ApplicationFormUpdateConflictException;
import com.example.springeventsample.dto.ErrorResponseDto;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 例外を、共通の形式のレスポンスに変換する
 * <p>
 * Spring MVC の例外 (404、405 など) は、継承元が決めるステータスのまま返す。
 * 業務の例外を追加する場合は、例外ごとに {@link ExceptionHandler} のメソッドを追加する
 */
@Slf4j
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String UNEXPECTED_ERROR_CODE = "SYSTEM_ERROR";

    private static final String UNEXPECTED_ERROR_MESSAGE = "システムエラーが発生しました";

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(@NotNull final Exception e, @NotNull final WebRequest request) {
        return handleExceptionInternal(e, null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @ExceptionHandler(ApplicationFormNotFoundException.class)
    ResponseEntity<ErrorResponseDto> handleApplicationFormNotFound(@NotNull final ApplicationFormNotFoundException e) {
        return new ResponseEntity<>(new ErrorResponseDto(e.getErrorCode(), e.getMessage()), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(ApplicationFormNotCancellableException.class)
    ResponseEntity<ErrorResponseDto> handleApplicationFormNotCancellable(
            @NotNull final ApplicationFormNotCancellableException e) {
        return new ResponseEntity<>(new ErrorResponseDto(e.getErrorCode(), e.getMessage()), HttpStatus.CONFLICT);
    }

    @ExceptionHandler(ApplicationFormUpdateConflictException.class)
    ResponseEntity<ErrorResponseDto> handleApplicationFormUpdateConflict(
            @NotNull final ApplicationFormUpdateConflictException e) {
        return new ResponseEntity<>(new ErrorResponseDto(e.getErrorCode(), e.getMessage()), HttpStatus.CONFLICT);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            @NotNull final Exception e,
            @Nullable final Object body,
            @NotNull final HttpHeaders headers,
            @NotNull final HttpStatusCode status,
            @NotNull final WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("リクエストの処理に失敗しました status={}", status.value(), e);
        }
        return super.handleExceptionInternal(e, body, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(
            @Nullable final Object body,
            @NotNull final HttpHeaders headers,
            @NotNull final HttpStatusCode status,
            @NotNull final WebRequest request) {
        // 5xx の原因は呼び出し元に返さず、ログだけに残す
        var error = !status.is5xxServerError()
                && status instanceof HttpStatus httpStatus
                && body instanceof ProblemDetail problem
                ? new ErrorResponseDto(httpStatus.name(), problem.getDetail())
                : new ErrorResponseDto(UNEXPECTED_ERROR_CODE, UNEXPECTED_ERROR_MESSAGE);
        return new ResponseEntity<>(error, headers, status);
    }
}
