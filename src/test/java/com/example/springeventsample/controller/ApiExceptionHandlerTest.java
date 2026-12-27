package com.example.springeventsample.controller;

import com.example.springeventsample.service.ApplicationFormService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ApplicationFormController.class)
@ExtendWith(OutputCaptureExtension.class)
class ApiExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ApplicationFormService applicationFormService;

    @Test
    void 想定外の例外は500で返し原因はログだけに残す(CapturedOutput output) throws Exception {
        when(applicationFormService.apply()).thenThrow(new IllegalStateException("テスト用の内部情報"));

        mockMvc.perform(post("/applications"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().json(
                        "{\"errorCode\":\"SYSTEM_ERROR\",\"errorMessage\":\"システムエラーが発生しました\"}",
                        JsonCompareMode.STRICT));

        assertThat(output).contains("リクエストの処理に失敗しました status=500", "テスト用の内部情報");
    }

    @Test
    void 許可していないメソッドは405のまま共通の形式で返す() throws Exception {
        mockMvc.perform(get("/applications"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, "POST"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.errorMessage").isNotEmpty());
    }

    @Test
    void 存在しないパスは404のまま共通の形式で返す() throws Exception {
        mockMvc.perform(get("/unknown"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"))
                .andExpect(jsonPath("$.errorMessage").isNotEmpty());
    }
}
