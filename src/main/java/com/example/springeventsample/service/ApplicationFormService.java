package com.example.springeventsample.service;

import com.example.springeventsample.dto.ApplicationFormResponseDto;

public interface ApplicationFormService {
    /**
     * 申し込みを受け付ける
     *
     * 適格判定がNGの場合も、NGのステータスで申込みを登録する
     *
     * @return 登録した申込みのIDとステータス
     */
    ApplicationFormResponseDto apply();
}
