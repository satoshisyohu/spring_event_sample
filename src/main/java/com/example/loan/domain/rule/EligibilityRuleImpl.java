package com.example.loan.domain.rule;

import com.example.loan.code.TransactionType;
import com.example.loan.dto.EligibilityContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class EligibilityRuleImpl implements EligibilityRule<EligibilityContext> {
    private final ConfigBehavior configBehavior;

    @Override
    public boolean validate(TransactionType type, EligibilityContext context) {
        var config = configBehavior.getConfig(type);
        return config.getConfigBases().stream().allMatch(configBase ->
                configBase.validate(context,config.getEligibilityConfig()));
    }
}
