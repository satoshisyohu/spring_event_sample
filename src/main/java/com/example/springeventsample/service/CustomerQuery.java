package com.example.springeventsample.service;

import com.example.springeventsample.domain.customer.CustomerBase;

/**
 * 顧客情報を取得する
 */
public interface CustomerQuery {

    CustomerBase findCustomer();
}
