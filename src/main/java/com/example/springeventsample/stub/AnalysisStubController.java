package com.example.springeventsample.stub;

import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * 外部の分析サービスの代わり。受け付けたことをログに出力するだけで、分析はしない
 * <p>
 * 別のアプリケーションとして扱うため、リクエストの型は送信側と共有しない。
 * 実際の分析サービスに接続する場合は 環境変数 ANALYSIS_BASE_URL を変更し、このパッケージを削除する
 */
@Slf4j
@RestController
@RequestMapping("/stub/application-analyses")
public class AnalysisStubController {

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void accept(@NotNull final @RequestBody AnalysisRequest request) {
        log.info("[スタブ] 分析の依頼を受け付けました applicationId={}, status={}, appliedAt={}",
                request.applicationId(), request.status(), request.appliedAt());
    }

    record AnalysisRequest(
            Long applicationId,
            String status,
            Instant appliedAt
    ) {
    }
}
