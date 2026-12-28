package com.example.springeventsample.service;

import com.example.springeventsample.domain.applicationform.ApplicationFormNotCancellableException;
import com.example.springeventsample.domain.applicationform.ApplicationFormNotFoundException;
import com.example.springeventsample.domain.applicationform.ApplicationFormUpdateConflictException;
import com.example.springeventsample.dto.ApplicationFormDetailResponseDto;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import jakarta.validation.constraints.NotNull;

public interface ApplicationFormService {
    /**
     * 申し込みを受け付ける
     *
     * 適格判定がNGの場合も、NGのステータスで申込みを登録する
     *
     * @return 登録した申込みのIDとステータス
     */
    ApplicationFormResponseDto apply();

    /**
     * 申込みを1件取得する
     *
     * @return 申込みのID、ステータス、申込み日時
     * @throws ApplicationFormNotFoundException 指定したIDの申込みがない場合
     */
    ApplicationFormDetailResponseDto get(@NotNull Long applicationId);

    /**
     * 受け付け済みの申込みを取り消す
     *
     * @return 申込みのIDと、取り消し後のステータス
     * @throws ApplicationFormNotFoundException 指定したIDの申込みがない場合
     * @throws ApplicationFormNotCancellableException ステータスが APPLIED 以外の場合
     * @throws ApplicationFormUpdateConflictException 同時に更新された場合
     */
    ApplicationFormResponseDto cancel(@NotNull Long applicationId);
}
