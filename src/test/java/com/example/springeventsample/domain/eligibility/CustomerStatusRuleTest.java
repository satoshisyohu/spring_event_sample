package com.example.springeventsample.domain.eligibility;

import com.example.springeventsample.domain.customer.Customer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerStatusRuleTest {

    private final CustomerStatusRule rule = new CustomerStatusRule();

    @ParameterizedTest
    @CsvSource({"ACTIVE, true", "active, true", "SUSPENDED, false", ", false"})
    void 申込みではACTIVEの顧客だけを適格とする(String customerStatus, boolean expected) {
        assertEquals(expected, rule.isSatisfied(context(customerStatus), new ApplicationFormCriteria()));
    }

    @Test
    void 適格とするステータスは基準値で決まる() {
        assertTrue(rule.isSatisfied(context("SUSPENDED"), () -> List.of("ACTIVE", "SUSPENDED")));
    }

    private static EligibilityContext context(String customerStatus) {
        return new EligibilityContext(new Customer(customerStatus));
    }
}
