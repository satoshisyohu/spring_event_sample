package com.example.springeventsample.domain.eligibility;

import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 取引の種類に応じたルールで、適格かどうかを判定する
 */
@Service
@RequiredArgsConstructor
public class EligibilityDomainService {

    private final EligibilityRuleRegistry ruleRegistry;

    /**
     * 対象のルールをすべて満たす場合に、適格とする
     */
    public boolean isEligible(@NotNull final TransactionType type, @NotNull final EligibilityContext context) {
        var ruleSet = ruleRegistry.get(type);
        return ruleSet.rules().stream().allMatch(rule -> rule.isSatisfied(context, ruleSet.criteria()));
    }
}
