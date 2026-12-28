package com.example.springeventsample.domain.eligibility

import com.example.springeventsample.domain.customer.Customer
import spock.lang.Specification

class CustomerStatusRuleSpec extends Specification {

    def rule = new CustomerStatusRule()

    def "申込みでは、ACTIVEの顧客だけを適格とする (#customerStatus)"() {
        expect:
        rule.isSatisfied(context(customerStatus), new ApplicationFormCriteria()) == expected

        where:
        customerStatus || expected
        "ACTIVE"       || true
        "active"       || true
        "SUSPENDED"    || false
        null           || false
    }

    def "適格とするステータスは、基準値で決まる"() {
        given:
        EligibilityCriteria criteria = { ["ACTIVE", "SUSPENDED"] }

        expect:
        rule.isSatisfied(context("SUSPENDED"), criteria)
    }

    private static EligibilityContext context(String customerStatus) {
        new EligibilityContext(new Customer(customerStatus))
    }
}
