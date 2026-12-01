package com.example.springeventsample.adapter.grpc;

import com.example.springeventsample.dto.Customer;
import com.example.springeventsample.dto.CustomerBase;
import org.springframework.stereotype.Component;

@Component
public class CustomerQuery {

    /**
     * 仮実装: 常に有効な顧客を返す
     */
    public CustomerBase findCustomer() {
        return new Customer("ACTIVE");
    }
}
