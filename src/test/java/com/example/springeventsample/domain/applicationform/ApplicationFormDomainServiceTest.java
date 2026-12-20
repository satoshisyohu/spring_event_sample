package com.example.springeventsample.domain.applicationform;

import com.example.springeventsample.domain.customer.Customer;
import com.example.springeventsample.domain.eligibility.EligibilityContext;
import com.example.springeventsample.domain.eligibility.EligibilityDomainService;
import com.example.springeventsample.domain.eligibility.TransactionType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ApplicationFormDomainServiceTest {

    private final EligibilityDomainService eligibilityDomainService = mock(EligibilityDomainService.class);

    private final ApplicationFormRepository repository = mock(ApplicationFormRepository.class);

    @ParameterizedTest
    @CsvSource({"true, APPLIED", "false, REJECTED"})
    void 判定結果に応じたステータスで登録し登録した申込みを返す(boolean eligible, ApplicationStatus expected) {
        var context = new EligibilityContext(new Customer("ACTIVE"));
        when(eligibilityDomainService.isEligible(TransactionType.APPLICATION, context)).thenReturn(eligible);
        var now = LocalDateTime.of(2026, 1, 2, 9, 0);
        var registered = new ApplicationForm(42L, expected, now, now);
        when(repository.register(expected, "tester", now)).thenReturn(registered);

        var applied = new ApplicationFormDomainService(eligibilityDomainService, repository)
                .apply(context, "tester", now);

        assertSame(registered, applied);
    }
}
