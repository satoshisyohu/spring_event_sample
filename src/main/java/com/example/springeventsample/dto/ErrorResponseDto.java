package com.example.springeventsample.dto;

/**
 * エラー時のレスポンス
 *
 * @param errorCode    エラーの種類。呼び出し元は、文言ではなくこの値で処理を分ける
 * @param errorMessage 呼び出し元に返してよい内容だけを入れる。例外の詳細は含めない
 */
public record ErrorResponseDto(
        String errorCode,
        String errorMessage
) {
}
