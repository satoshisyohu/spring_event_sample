package com.example.springeventsample.code;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
public enum TransactionType {

    APPLICATION("application");


    private final String code;

    TransactionType(String code) {
        this.code = code;
    }

}
