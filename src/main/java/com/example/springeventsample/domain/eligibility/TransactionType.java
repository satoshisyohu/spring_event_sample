package com.example.springeventsample.domain.eligibility;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum TransactionType {

    APPLICATION("application");

    private final String code;
}
