package com.example.loan.config;

import java.util.List;

public class ApplicationFormConfig implements EligibilityConfig {
    @Override
    public List<String> getCustomerStatus() {
        return List.of("ACTIVE");
    }
}
