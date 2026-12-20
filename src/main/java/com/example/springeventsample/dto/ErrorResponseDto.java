package com.example.springeventsample.dto;

/**
 * エラー時のレスポンス
 *
 * @param errorMessage 呼び出し元に返してよい内容だけを入れる。例外の詳細は含めない
 */
public record ErrorResponseDto(
        String errorMessage
) {
}
