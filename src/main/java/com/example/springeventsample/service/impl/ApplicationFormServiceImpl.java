package com.example.springeventsample.service.impl;

import com.example.springeventsample.adapter.entity.ApplicationFormEntity;
import com.example.springeventsample.adapter.grpc.CustomerQuery;
import com.example.springeventsample.adapter.repository.ApplicationFormRepository;
import com.example.springeventsample.code.ApplicationStatus;
import com.example.springeventsample.code.TransactionType;
import com.example.springeventsample.domain.rule.EligibilityRule;
import com.example.springeventsample.dto.EligibilityContext;
import com.example.springeventsample.dto.ApplicationFormResponseDto;
import com.example.springeventsample.event.ApplicationFormUpdatedEvent;
import com.example.springeventsample.service.ApplicationFormService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ApplicationFormServiceImpl implements ApplicationFormService {

    // 仮実装: 認証がないため登録者・更新者は固定値
    private static final String OPERATOR = "system";

    private final CustomerQuery customerQuery;
    private final EligibilityRule<EligibilityContext> eligibilityRule;
    private final ApplicationFormRepository applicationFormRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional
    public ApplicationFormResponseDto apply() {

        var context = new EligibilityContext(customerQuery.findCustomer());
        var status = eligibilityRule.validate(TransactionType.APPLICATION, context)
                ? ApplicationStatus.APPLIED
                : ApplicationStatus.REJECTED;

        var saved = applicationFormRepository.save(
                ApplicationFormEntity.apply(status, OPERATOR, LocalDateTime.now()));

        eventPublisher.publishEvent(new ApplicationFormUpdatedEvent(saved));

        return new ApplicationFormResponseDto(saved.getId(), saved.getStatus());
    }
}
