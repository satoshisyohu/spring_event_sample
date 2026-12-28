package com.example.springeventsample.domain.applicationform

import com.example.springeventsample.domain.eligibility.EligibilityDomainService
import spock.lang.Specification

import java.time.LocalDateTime

class ApplicationFormDomainServiceSpec extends Specification {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 2, 9, 0)

    static final LocalDateTime APPLIED_AT = LocalDateTime.of(2026, 1, 1, 9, 0)

    EligibilityDomainService eligibilityDomainService = Mock()

    ApplicationFormRepository repository = Mock()

    def domainService = new ApplicationFormDomainService(eligibilityDomainService, repository)

    def "APPLIEDの申込みは、CANCELLEDに更新し、更新後の申込みを返す"() {
        given:
        def cancelled = new ApplicationForm(42L, ApplicationStatus.CANCELLED, APPLIED_AT, NOW)
        repository.findById(42L) >> Optional.of(
                new ApplicationForm(42L, ApplicationStatus.APPLIED, APPLIED_AT, APPLIED_AT))

        when:
        def result = domainService.cancel(42L, "tester", NOW)

        then:
        1 * repository.updateStatus(42L, ApplicationStatus.CANCELLED, "tester", NOW) >> cancelled
        result.is(cancelled)
    }

    def "#statusの申込みは取り消せず、ApplicationFormNotCancellableExceptionを投げて更新しない"() {
        given:
        repository.findById(42L) >> Optional.of(new ApplicationForm(42L, status, APPLIED_AT, APPLIED_AT))

        when:
        domainService.cancel(42L, "tester", NOW)

        then:
        def e = thrown(ApplicationFormNotCancellableException)
        e.errorCode == "APPLICATION_FORM_NOT_CANCELLABLE"
        e.message == "取り消せない状態の申込みです"
        e.applicationId == 42L
        e.status == status
        0 * repository.updateStatus(*_)

        where:
        status << [ApplicationStatus.REJECTED, ApplicationStatus.CANCELLED]
    }

    def "申込みがなければ、ApplicationFormNotFoundExceptionを投げて更新しない"() {
        given:
        repository.findById(42L) >> Optional.empty()

        when:
        domainService.cancel(42L, "tester", NOW)

        then:
        def e = thrown(ApplicationFormNotFoundException)
        e.errorCode == "APPLICATION_FORM_NOT_FOUND"
        e.applicationId == 42L
        0 * repository.updateStatus(*_)
    }
}
