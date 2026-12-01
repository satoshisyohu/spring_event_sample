package com.example.springeventsample.config;


import com.example.springeventsample.code.RuleId;
import com.example.springeventsample.dto.EligibilityContext;

public interface ConfigBase {

    RuleId ruleId();

    /**
     * 有効化判定する
     */
    boolean validate(EligibilityContext context,EligibilityConfig config);
}
