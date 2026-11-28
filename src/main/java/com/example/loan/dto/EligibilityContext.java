package com.example.loan.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Getter
public class EligibilityContext {

    private final CustomerBase customer;

}
