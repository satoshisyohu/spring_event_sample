package com.example.springeventsample.domain.eligibility;

import java.util.List;

/**
 * 適格判定の基準値。取引の種類ごとに定義する
 */
public interface EligibilityCriteria {

    // 適格とする顧客のステータス
    List<String> getCustomerStatus();
}
