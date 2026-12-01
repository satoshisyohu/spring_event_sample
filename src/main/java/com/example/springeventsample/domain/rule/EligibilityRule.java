package com.example.springeventsample.domain.rule;

import com.example.springeventsample.code.TransactionType;
import com.example.springeventsample.dto.EligibilityContext;

public interface EligibilityRule<T> {

    boolean validate(TransactionType code, T context);
}
