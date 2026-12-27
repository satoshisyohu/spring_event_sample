package com.example.springeventsample.domain.eligibility;

import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 取引の種類ごとに、適用するルールの組を定義する
 */
@Component
public class EligibilityRuleRegistry {

    private final Map<TransactionType, EligibilityRuleSet> ruleSets;

    public EligibilityRuleRegistry(@NotNull final List<EligibilityRule> rules) {
        var rulesById = rules.stream()
                .collect(Collectors.toMap(EligibilityRule::ruleId, Function.identity()));
        ruleSets = Map.of(TransactionType.APPLICATION, new EligibilityRuleSet(
                new ApplicationFormCriteria(), List.of(rulesById.get(RuleId.CUSTOMER_STATUS))));
    }

    public EligibilityRuleSet get(@NotNull final TransactionType type) {
        var ruleSet = ruleSets.get(type);
        if (ruleSet == null) {
            throw new IllegalArgumentException("Unsupported transaction type: " + type);
        }
        return ruleSet;
    }
}
