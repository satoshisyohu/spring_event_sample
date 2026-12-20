package com.example.springeventsample.domain.eligibility;

import com.example.springeventsample.domain.customer.CustomerBase;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
@Getter
public class EligibilityContext {

    private final CustomerBase customer;

}
