package com.example.loan.config;


import com.example.loan.code.RuleId;
import com.example.loan.dto.EligibilityContext;

public interface ConfigBase {

    RuleId ruleId();

    /**
     * 有効化判定する
     */
    boolean validate(EligibilityContext context,EligibilityConfig config);
}
