package com.example.springeventsample.service.impl;

import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.domain.applicationform.ApplicationFormDomainService;
import com.example.springeventsample.domain.applicationform.ApplicationFormNotFoundException;
import com.example.springeventsample.domain.applicationform.ApplicationFormRepository;
import com.example.springeventsample.domain.applicationform.ApplicationFormUpdatedEvent;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import com.example.springeventsample.domain.customer.Customer;
import com.example.springeventsample.dto.ApplicationFormDetailResponseDto;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import com.example.springeventsample.service.CustomerQuery;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationFormServiceImplTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 2, 9, 0);

    private static final ZoneId ZONE = ZoneId.of("Asia/Tokyo");

    private final CustomerQuery customerQuery = mock(CustomerQuery.class);

    private final ApplicationFormDomainService domainService = mock(ApplicationFormDomainService.class);

    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);

    private final ApplicationFormRepository repository = mock(ApplicationFormRepository.class);

    private final Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);

    private final ApplicationFormServiceImpl service =
            new ApplicationFormServiceImpl(customerQuery, domainService, eventPublisher, clock, repository);

    @Test
    void Clockの現在時刻で登録し登録した申込みのイベントをPublishする() {
        var registered = new ApplicationForm(42L, ApplicationStatus.APPLIED, NOW, NOW);
        when(customerQuery.findCustomer()).thenReturn(new Customer("ACTIVE"));
        when(domainService.apply(any(), anyString(), eq(NOW))).thenReturn(registered);

        var response = service.apply();

        assertThat(response).isEqualTo(new ApplicationFormResponseDto(42L, ApplicationStatus.APPLIED));
        verify(eventPublisher).publishEvent(new ApplicationFormUpdatedEvent(registered));
    }

    @Test
    void 申込みがあればIDとステータスと申込み日時を返す() {
        // 更新日時はレスポンスに含めないため、申込み日時と異なる値にする
        var found = new ApplicationForm(42L, ApplicationStatus.REJECTED, NOW, NOW.plusHours(1));
        when(repository.findById(42L)).thenReturn(Optional.of(found));

        var response = service.get(42L);

        assertThat(response).isEqualTo(new ApplicationFormDetailResponseDto(42L, ApplicationStatus.REJECTED, NOW));
    }

    @Test
    void 申込みがなければApplicationFormNotFoundExceptionを投げる() {
        when(repository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(42L))
                .isInstanceOfSatisfying(ApplicationFormNotFoundException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo("APPLICATION_FORM_NOT_FOUND");
                    assertThat(e.getApplicationId()).isEqualTo(42L);
                });
    }
}
