package com.example.springeventsample.adapter.grpc;

import com.example.springeventsample.domain.customer.Customer;
import com.example.springeventsample.domain.customer.CustomerBase;
import com.example.springeventsample.service.CustomerQuery;
import org.springframework.stereotype.Component;

@Component
public class CustomerQueryImpl implements CustomerQuery {

    /**
     * 仮実装: 常に有効な顧客を返す
     */
    @Override
    public CustomerBase findCustomer() {
        return new Customer("ACTIVE");
    }
}
