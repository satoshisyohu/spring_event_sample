package com.example.springeventsample.domain.eligibility;

import lombok.Getter;

@Getter
public enum TransactionType {

    APPLICATION("application");


    private final String code;

    TransactionType(String code) {
        this.code = code;
    }

}
