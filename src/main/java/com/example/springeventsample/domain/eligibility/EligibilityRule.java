package com.example.springeventsample.domain.eligibility;

import jakarta.validation.constraints.NotNull;

/**
 * 適格判定のルール。1つの観点だけを判定する
 */
public interface EligibilityRule {

    RuleId ruleId();

    /**
     * 基準を満たすか
     */
    boolean isSatisfied(@NotNull EligibilityContext context, @NotNull EligibilityCriteria criteria);
}
