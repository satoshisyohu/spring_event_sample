package com.example.springeventsample.controller;

import com.example.springeventsample.adapter.repository.ApplicationFormJpaRepository;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import com.example.springeventsample.domain.customer.Customer;
import com.example.springeventsample.service.CustomerQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ApplicationFormControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationFormJpaRepository repository;

    @MockitoSpyBean
    private CustomerQuery customerQuery;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }

    @Test
    void 顧客の状態が有効なら申込みレコードを登録する() throws Exception {
        mockMvc.perform(post("/applications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.applicationId").isNumber())
                .andExpect(jsonPath("$.status").value("APPLIED"));

        var records = repository.findAll();
        assertEquals(1, records.size());
        assertEquals(ApplicationStatus.APPLIED, records.get(0).getStatus());
        assertEquals("system", records.get(0).getCreatedBy());
        assertEquals("system", records.get(0).getUpdatedBy());
    }

    @Test
    void 顧客の状態が無効ならNGステータスで申込みレコードを登録する() throws Exception {
        doReturn(new Customer("SUSPENDED")).when(customerQuery).findCustomer();

        mockMvc.perform(post("/applications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.applicationId").isNumber())
                .andExpect(jsonPath("$.status").value("REJECTED"));

        var records = repository.findAll();
        assertEquals(1, records.size());
        assertEquals(ApplicationStatus.REJECTED, records.get(0).getStatus());
    }
}
