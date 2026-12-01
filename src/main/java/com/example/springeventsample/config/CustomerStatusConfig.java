package com.example.springeventsample.config;

import com.example.springeventsample.code.RuleId;
import com.example.springeventsample.dto.EligibilityContext;
import org.springframework.stereotype.Component;


@Component
public class CustomerStatusConfig implements ConfigBase {
    @Override
    public RuleId ruleId() {
        return RuleId.CUSTOMER_STATUS;
    }

    @Override
    public boolean validate(EligibilityContext context,EligibilityConfig config) {
        return context.getCustomer().validCustomerStatus();
    }

}
