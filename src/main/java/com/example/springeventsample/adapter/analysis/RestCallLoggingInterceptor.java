package com.example.springeventsample.adapter.analysis;

import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.time.Duration;

/**
 * RESTの呼び出しごとに、メソッド、パス、ステータス、所要時間をログに出力する。再送した場合は、送った回数だけ出力する
 * <p>
 * クエリー、ヘッダー、ボディには認証情報や個人情報が含まれる可能性があるため、出力しない
 */
@Slf4j
class RestCallLoggingInterceptor implements ClientHttpRequestInterceptor {

    @Override
    public ClientHttpResponse intercept(
            @NotNull final HttpRequest request,
            @NotNull final byte[] body,
            @NotNull final ClientHttpRequestExecution execution)
            throws IOException {
        var startedAt = System.nanoTime();
        try {
            var response = execution.execute(request, body);
            log(request, String.valueOf(response.getStatusCode().value()), startedAt);
            return response;
        } catch (IOException e) {
            // 接続の失敗とタイムアウトは応答がないため、ステータスの代わりに例外の種類を出力する
            log(request, e.getClass().getSimpleName(), startedAt);
            throw e;
        }
    }

    private static void log(@NotNull final HttpRequest request, @NotNull final String status, final long startedAt) {
        log.info("REST呼び出し method={}, path={}, status={}, elapsedMillis={}",
                request.getMethod(), request.getURI().getPath(), status,
                Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
    }
}
