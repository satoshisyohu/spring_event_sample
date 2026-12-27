package com.example.springeventsample.service;

import com.example.springeventsample.domain.applicationform.ApplicationForm;
import jakarta.validation.constraints.NotNull;

/**
 * 外部の分析サービスに、申込みの分析を依頼する
 */
public interface ApplicationFormAnalysisClient {

    /**
     * 依頼を受け付けてもらうところまでを行い、分析の結果は待たない。失敗した場合は例外を送出する
     */
    void requestAnalysis(@NotNull ApplicationForm applicationForm);
}
