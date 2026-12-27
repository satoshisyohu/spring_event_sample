package com.example.springeventsample.domain.applicationform;

import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 申込みの保存先
 */
public interface ApplicationFormRepository {

    /**
     * 申込みを新しく登録する
     *
     * @return 登録した申込み。採番後のIDを持つ
     */
    ApplicationForm register(@NotNull ApplicationStatus status, @NotNull String operator, @NotNull LocalDateTime now);

    /**
     * 申込みをIDで取得する
     *
     * @return 申込み。ない場合は空
     */
    Optional<ApplicationForm> findById(@NotNull Long id);
}
