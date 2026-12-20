package com.example.springeventsample.domain.applicationform;

import com.example.springeventsample.domain.DomainEvent;

/**
 * 申込みが登録・更新されたことを表すイベント
 *
 * @param applicationForm 更新後の申込み
 */
public record ApplicationFormUpdatedEvent(
        ApplicationForm applicationForm
) implements DomainEvent {
}
