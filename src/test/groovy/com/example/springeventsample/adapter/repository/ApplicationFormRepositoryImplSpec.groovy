package com.example.springeventsample.adapter.repository

import com.example.springeventsample.adapter.entity.ApplicationFormEntity
import com.example.springeventsample.domain.applicationform.ApplicationFormUpdateConflictException
import com.example.springeventsample.domain.applicationform.ApplicationStatus
import org.springframework.orm.ObjectOptimisticLockingFailureException
import spock.lang.Specification

import java.time.LocalDateTime

class ApplicationFormRepositoryImplSpec extends Specification {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 2, 9, 0)

    ApplicationFormJpaRepository jpaRepository = Mock()

    def repository = new ApplicationFormRepositoryImpl(jpaRepository)

    def "同時に更新された場合は、元の例外を原因に持つApplicationFormUpdateConflictExceptionに変換する"() {
        given:
        def original = new ObjectOptimisticLockingFailureException(ApplicationFormEntity, 42L)
        jpaRepository.findById(42L) >> Optional.of(
                ApplicationFormEntity.apply(ApplicationStatus.APPLIED, "tester", NOW.minusDays(1)))
        jpaRepository.saveAndFlush(_) >> { throw original }

        when:
        repository.updateStatus(42L, ApplicationStatus.CANCELLED, "tester", NOW)

        then:
        def e = thrown(ApplicationFormUpdateConflictException)
        e.errorCode == "APPLICATION_FORM_UPDATE_CONFLICT"
        e.applicationId == 42L
        e.cause.is(original)
    }
}
