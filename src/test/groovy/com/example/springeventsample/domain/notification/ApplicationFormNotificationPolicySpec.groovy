package com.example.springeventsample.domain.notification

import com.example.springeventsample.domain.applicationform.ApplicationForm
import com.example.springeventsample.domain.applicationform.ApplicationFormUpdatedEvent
import com.example.springeventsample.domain.applicationform.ApplicationStatus
import spock.lang.Specification

import java.time.LocalDateTime

class ApplicationFormNotificationPolicySpec extends Specification {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 2, 9, 0)

    def policy = new ApplicationFormNotificationPolicy()

    def "CANCELLEDの申込みのイベントは、通知しない"() {
        given:
        def event = new ApplicationFormUpdatedEvent(
                new ApplicationForm(42L, ApplicationStatus.CANCELLED, NOW.minusDays(1), NOW))

        expect:
        policy.toNotification(event) == Optional.empty()
    }
}
