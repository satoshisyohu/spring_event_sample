package com.example.springeventsample.domain.applicationform;

import java.time.LocalDateTime;

/**
 * 申込みの保存先
 */
public interface ApplicationFormRepository {

    /**
     * 申込みを新しく登録する
     *
     * @return 登録した申込み。採番後のIDを持つ
     */
    ApplicationForm register(ApplicationStatus status, String operator, LocalDateTime now);
}
