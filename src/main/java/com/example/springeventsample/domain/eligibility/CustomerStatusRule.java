package com.example.springeventsample.domain.eligibility;

import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Component;

/**
 * 顧客のステータスが、適格とするステータスに含まれるか
 */
@Component
public class CustomerStatusRule implements EligibilityRule {

    @Override
    public RuleId ruleId() {
        return RuleId.CUSTOMER_STATUS;
    }

    @Override
    public boolean isSatisfied(@NotNull final EligibilityContext context, @NotNull final EligibilityCriteria criteria) {
        return context.getCustomer().hasStatusIn(criteria.getCustomerStatus());
    }
}
