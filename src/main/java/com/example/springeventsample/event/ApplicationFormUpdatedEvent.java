package com.example.springeventsample.event;

import com.example.springeventsample.adapter.entity.ApplicationFormEntity;

/**
 * 申込みが登録・更新されたことを表すイベント
 *
 * @param applicationForm 更新後の申込み。受け取り側では参照のみ行う
 */
public record ApplicationFormUpdatedEvent(
        ApplicationFormEntity applicationForm
) implements DomainEvent {
}
