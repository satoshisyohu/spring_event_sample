package com.example.springeventsample.domain.customer;

import java.util.List;

public interface CustomerBase {
    /**
     * 顧客のステータスが、指定したステータスのいずれかに一致するか。大文字と小文字は区別しない
     */
    boolean hasStatusIn(List<String> statuses);
}
