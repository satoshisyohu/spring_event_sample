package com.example.springeventsample.domain.eligibility;

import java.util.List;

/**
 * 1つの取引の種類に適用する、基準値とルールの組
 */
public record EligibilityRuleSet(
        EligibilityCriteria criteria,
        List<EligibilityRule> rules
) {
}
