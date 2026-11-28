package com.example.loan.domain.rule;

import com.example.loan.code.RuleId;
import com.example.loan.code.TransactionType;
import com.example.loan.config.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class ConfigBehavior {

    private final Map<TransactionType, EligibilityChecker> configMap;

    @Autowired
    public ConfigBehavior(List<ConfigBase> rules) {
        var registry = rules.stream()
                .collect(Collectors.toMap(ConfigBase::ruleId, Function.identity()));
        configMap = Map.of(TransactionType.APPLICATION, new EligibilityChecker(
                        new ApplicationFormConfig(), List.of(registry.get(RuleId.CUSTOMER_STATUS)))
        );
    }

    public EligibilityChecker getConfig(TransactionType type) {
        var config = configMap.get(type);
        if (Objects.isNull(config)) {
            throw new IllegalArgumentException("Unsupported transaction type: " + type);
        }

        return config;


    }
}
