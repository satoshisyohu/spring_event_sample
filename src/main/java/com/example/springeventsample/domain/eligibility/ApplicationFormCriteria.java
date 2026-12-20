package com.example.springeventsample.domain.eligibility;

import java.util.List;

/**
 * 申込みの基準値
 */
public class ApplicationFormCriteria implements EligibilityCriteria {

    @Override
    public List<String> getCustomerStatus() {
        return List.of("ACTIVE");
    }
}
