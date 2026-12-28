package com.example.springeventsample.adapter.entity

import com.example.springeventsample.domain.applicationform.ApplicationStatus
import spock.lang.Specification

import java.time.LocalDateTime

class ApplicationFormEntitySpec extends Specification {

    static final LocalDateTime APPLIED_AT = LocalDateTime.of(2026, 1, 1, 9, 0)

    static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 2, 9, 0)

    def "ステータスの変更では、ステータスと更新日時・更新者を変え、登録日時・登録者・申込み日時は変えない"() {
        given:
        def entity = ApplicationFormEntity.apply(ApplicationStatus.APPLIED, "applicant", APPLIED_AT)

        when:
        entity.changeStatus(ApplicationStatus.CANCELLED, "canceller", NOW)

        then:
        entity.status == ApplicationStatus.CANCELLED
        entity.updatedAt == NOW
        entity.updatedBy == "canceller"
        entity.createdAt == APPLIED_AT
        entity.createdBy == "applicant"
        entity.appliedAt == APPLIED_AT
    }
}
