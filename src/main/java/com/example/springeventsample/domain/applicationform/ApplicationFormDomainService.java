package com.example.springeventsample.domain.applicationform;

import com.example.springeventsample.domain.eligibility.EligibilityContext;
import com.example.springeventsample.domain.eligibility.EligibilityDomainService;
import com.example.springeventsample.domain.eligibility.TransactionType;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 申込みの適格判定と登録を行う
 * <p>
 * トランザクションの開始とイベントの Publish は、呼び出し側のサービスが行う
 */
@Service
@RequiredArgsConstructor
public class ApplicationFormDomainService {

    private final EligibilityDomainService eligibilityDomainService;
    private final ApplicationFormRepository applicationFormRepository;

    /**
     * 適格判定の結果に応じたステータスで、申込みを登録する。判定がNGの場合も登録する
     *
     * @return 登録した申込み
     */
    public ApplicationForm apply(
            @NotNull final EligibilityContext context,
            @NotNull final String operator,
            @NotNull final LocalDateTime now) {
        var status = eligibilityDomainService.isEligible(TransactionType.APPLICATION, context)
                ? ApplicationStatus.APPLIED
                : ApplicationStatus.REJECTED;

        return applicationFormRepository.register(status, operator, now);
    }
}
