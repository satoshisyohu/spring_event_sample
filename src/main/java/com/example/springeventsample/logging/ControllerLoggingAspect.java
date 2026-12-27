package com.example.springeventsample.logging;

import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * コントローラーの処理の開始と終了をログに出力する
 * <p>
 * 引数と戻り値は、個人情報などが含まれる可能性があるため出力しない。
 * 非同期の通知は別のスレッドで行うため、終了のログより後に出力されることがある
 */
@Slf4j
@Aspect
@Component
public class ControllerLoggingAspect {

    @Around("within(com.example.springeventsample..*) "
            + "&& @within(org.springframework.web.bind.annotation.RestController)")
    public Object logController(@NotNull final ProceedingJoinPoint joinPoint) throws Throwable {
        var handler = joinPoint.getSignature().getDeclaringType().getSimpleName()
                + "." + joinPoint.getSignature().getName();
        log.info("コントローラーの処理を開始します handler={}", handler);

        var startedAt = System.nanoTime();
        try {
            var result = joinPoint.proceed();
            log.info("コントローラーの処理を終了します handler={}, durationMs={}", handler, elapsedMillis(startedAt));
            return result;
        } catch (Throwable e) {
            // 例外の内容は、例外を処理する側で出力する。ここでは種類だけを出力する
            log.warn("コントローラーの処理が例外で終了します handler={}, durationMs={}, exception={}",
                    handler, elapsedMillis(startedAt), e.getClass().getName());
            throw e;
        }
    }

    private static long elapsedMillis(final long startedAt) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
    }
}
