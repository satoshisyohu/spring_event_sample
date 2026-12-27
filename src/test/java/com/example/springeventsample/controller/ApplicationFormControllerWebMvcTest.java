package com.example.springeventsample.controller;

import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import com.example.springeventsample.dto.ApplicationFormDetailResponseDto;
import com.example.springeventsample.service.ApplicationFormService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * service をモックにして、HTTP のリクエストとレスポンスの変換だけを確認する
 */
@WebMvcTest(ApplicationFormController.class)
class ApplicationFormControllerWebMvcTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApplicationFormService applicationFormService;

    @Test
    void 申込みの取得結果を200のJSONで返す() throws Exception {
        when(applicationFormService.get(1L)).thenReturn(new ApplicationFormDetailResponseDto(
                1L, ApplicationStatus.APPLIED, LocalDateTime.of(2026, 12, 27, 10, 15, 30)));

        mockMvc.perform(get("/applications/1"))
                .andExpect(status().isOk())
                .andExpect(content().json(
                        "{\"applicationId\":1,\"status\":\"APPLIED\",\"appliedAt\":\"2026-12-27T10:15:30\"}",
                        JsonCompareMode.STRICT));
    }

    @Test
    void 申込みIDが数値でなければ400で返す() throws Exception {
        mockMvc.perform(get("/applications/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.errorMessage").isNotEmpty());
    }
}
