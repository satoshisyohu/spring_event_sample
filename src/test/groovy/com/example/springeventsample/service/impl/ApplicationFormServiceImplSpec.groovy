package com.example.springeventsample.service.impl

import com.example.springeventsample.domain.applicationform.ApplicationForm
import com.example.springeventsample.domain.applicationform.ApplicationFormDomainService
import com.example.springeventsample.domain.applicationform.ApplicationFormNotFoundException
import com.example.springeventsample.domain.applicationform.ApplicationFormRepository
import com.example.springeventsample.domain.applicationform.ApplicationFormUpdatedEvent
import com.example.springeventsample.domain.applicationform.ApplicationStatus
import com.example.springeventsample.domain.customer.Customer
import com.example.springeventsample.dto.ApplicationFormDetailResponseDto
import com.example.springeventsample.dto.ApplicationFormResponseDto
import com.example.springeventsample.service.CustomerQuery
import org.springframework.context.ApplicationEventPublisher
import spock.lang.Specification

import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId

class ApplicationFormServiceImplSpec extends Specification {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 2, 9, 0)

    static final ZoneId ZONE = ZoneId.of("Asia/Tokyo")

    CustomerQuery customerQuery = Mock()

    ApplicationFormDomainService domainService = Mock()

    ApplicationEventPublisher eventPublisher = Mock()

    ApplicationFormRepository repository = Mock()

    Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE)

    def service = new ApplicationFormServiceImpl(customerQuery, domainService, eventPublisher, clock, repository)

    def "Clockの現在時刻で登録し、登録した申込みのイベントをPublishする"() {
        given:
        def registered = new ApplicationForm(42L, ApplicationStatus.APPLIED, NOW, NOW)
        customerQuery.findCustomer() >> new Customer("ACTIVE")

        when:
        def response = service.apply()

        then:
        1 * domainService.apply(_, _, NOW) >> registered
        1 * eventPublisher.publishEvent(new ApplicationFormUpdatedEvent(registered))
        response == new ApplicationFormResponseDto(42L, ApplicationStatus.APPLIED)
    }

    def "申込みがあれば、IDとステータスと申込み日時を返す"() {
        given: "更新日時はレスポンスに含めないため、申込み日時と異なる値にする"
        repository.findById(42L) >> Optional.of(
                new ApplicationForm(42L, ApplicationStatus.REJECTED, NOW, NOW.plusHours(1)))

        expect:
        service.get(42L) == new ApplicationFormDetailResponseDto(42L, ApplicationStatus.REJECTED, NOW)
    }

    def "申込みがなければ、ApplicationFormNotFoundExceptionを投げる"() {
        given:
        repository.findById(42L) >> Optional.empty()

        when:
        service.get(42L)

        then:
        def e = thrown(ApplicationFormNotFoundException)
        e.errorCode == "APPLICATION_FORM_NOT_FOUND"
        e.applicationId == 42L
    }

    def "取り消しは、操作者systemとClockの現在時刻をドメインサービスに渡し、IDとステータスを返す"() {
        given: "申込み日時はレスポンスに含めないため、現在時刻と異なる値にする"
        def cancelled = new ApplicationForm(42L, ApplicationStatus.CANCELLED, NOW.minusDays(1), NOW)

        when:
        def response = service.cancel(42L)

        then:
        1 * domainService.cancel(42L, "system", NOW) >> cancelled
        response == new ApplicationFormResponseDto(42L, ApplicationStatus.CANCELLED)
    }

    def "取り消しでは、イベントをPublishしない"() {
        given:
        domainService.cancel(42L, _, _) >> new ApplicationForm(42L, ApplicationStatus.CANCELLED, NOW.minusDays(1), NOW)

        when:
        service.cancel(42L)

        then:
        0 * eventPublisher._
    }
}
