package com.example.springeventsample.domain.eligibility;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;

@Getter
public enum TransactionType {

    APPLICATION("application");


    private final String code;

    TransactionType(@NotNull final String code) {
        this.code = code;
    }

}
