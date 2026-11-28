package com.example.loan.domain.rule;

import com.example.loan.code.TransactionType;
import com.example.loan.dto.EligibilityContext;

public interface EligibilityRule<T> {

    boolean validate(TransactionType code, T context);
}
