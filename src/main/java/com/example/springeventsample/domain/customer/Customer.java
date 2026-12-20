package com.example.springeventsample.domain.customer;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;

@Getter
@RequiredArgsConstructor
public class Customer implements CustomerBase{
    private final String customerStatus;

    @Override
    public boolean hasStatusIn(List<String> statuses) {
        return statuses.stream().anyMatch(status -> status.equalsIgnoreCase(customerStatus));
    }
}
