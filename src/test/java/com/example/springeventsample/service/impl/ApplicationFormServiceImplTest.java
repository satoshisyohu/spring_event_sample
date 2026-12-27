package com.example.springeventsample.service.impl;

import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.domain.applicationform.ApplicationFormDomainService;
import com.example.springeventsample.domain.applicationform.ApplicationFormUpdatedEvent;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import com.example.springeventsample.domain.customer.Customer;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import com.example.springeventsample.service.CustomerQuery;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationFormServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 2, 9, 0);

    private final CustomerQuery customerQuery = mock(CustomerQuery.class);

    private final ApplicationFormDomainService domainService = mock(ApplicationFormDomainService.class);

    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);

    @Test
    void Clockの現在時刻で登録し登録した申込みのイベントをPublishする() {
        var zone = ZoneId.of("Asia/Tokyo");
        var clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone);
        var registered = new ApplicationForm(42L, ApplicationStatus.APPLIED, NOW, NOW);
        when(customerQuery.findCustomer()).thenReturn(new Customer("ACTIVE"));
        when(domainService.apply(any(), anyString(), eq(NOW))).thenReturn(registered);

        var response = new ApplicationFormServiceImpl(customerQuery, domainService, eventPublisher, clock).apply();

        assertThat(response).isEqualTo(new ApplicationFormResponseDto(42L, ApplicationStatus.APPLIED));
        verify(eventPublisher).publishEvent(new ApplicationFormUpdatedEvent(registered));
    }
}
