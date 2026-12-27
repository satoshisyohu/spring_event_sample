package com.example.springeventsample.service.impl;

import com.example.springeventsample.domain.applicationform.ApplicationFormDomainService;
import com.example.springeventsample.domain.applicationform.ApplicationFormUpdatedEvent;
import com.example.springeventsample.domain.eligibility.EligibilityContext;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import com.example.springeventsample.service.ApplicationFormService;
import com.example.springeventsample.service.CustomerQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ApplicationFormServiceImpl implements ApplicationFormService {

    // 仮実装: 認証がないため登録者・更新者は固定値
    private static final String OPERATOR = "system";

    private final CustomerQuery customerQuery;
    private final ApplicationFormDomainService applicationFormDomainService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Override
    @Transactional
    public ApplicationFormResponseDto apply() {

        var context = new EligibilityContext(customerQuery.findCustomer());
        var applied = applicationFormDomainService.apply(context, OPERATOR, LocalDateTime.now(clock));

        // リスナーはコミット後に動くため、トランザクションの中で Publish する
        eventPublisher.publishEvent(new ApplicationFormUpdatedEvent(applied));

        return new ApplicationFormResponseDto(applied.id(), applied.status());
    }
}
