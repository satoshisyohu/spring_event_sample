package com.example.springeventsample.dto;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class Customer implements CustomerBase{
    private final String customerStatus;

    @Override
    public boolean validCustomerStatus(){
        return "ACTIVE".equalsIgnoreCase(this.customerStatus);
    }
}
