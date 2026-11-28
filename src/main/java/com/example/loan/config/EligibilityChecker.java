package com.example.loan.config;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;

@RequiredArgsConstructor
@Getter
public class EligibilityChecker {
    private final EligibilityConfig eligibilityConfig;

    private final List<ConfigBase> configBases;
}
