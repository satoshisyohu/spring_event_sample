package com.example.springeventsample.controller

import com.example.springeventsample.domain.applicationform.ApplicationStatus
import com.example.springeventsample.dto.ApplicationFormDetailResponseDto
import com.example.springeventsample.service.ApplicationFormService
import org.spockframework.spring.SpringBean
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import spock.lang.Specification

import java.time.LocalDateTime

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * service をモックにして、HTTP のリクエストとレスポンスの変換だけを確認する
 */
@WebMvcTest(ApplicationFormController)
class ApplicationFormControllerWebMvcSpec extends Specification {

    @Autowired
    MockMvc mockMvc

    @SpringBean
    ApplicationFormService applicationFormService = Mock()

    def "申込みの取得結果を、200のJSONで返す"() {
        given:
        applicationFormService.get(1L) >> new ApplicationFormDetailResponseDto(
                1L, ApplicationStatus.APPLIED, LocalDateTime.of(2026, 12, 27, 10, 15, 30))

        expect:
        mockMvc.perform(get("/applications/1"))
                .andExpect(status().isOk())
                .andExpect(content().json(
                        '{"applicationId":1,"status":"APPLIED","appliedAt":"2026-12-27T10:15:30"}',
                        JsonCompareMode.STRICT))
    }

    def "申込みIDが数値でなければ、400を返す"() {
        expect:
        mockMvc.perform(get("/applications/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.length()').value(2))
                .andExpect(jsonPath('$.errorCode').value("BAD_REQUEST"))
                .andExpect(jsonPath('$.errorMessage').isNotEmpty())
    }

    def "取り消しで申込みIDが数値でなければ、400を返す"() {
        expect:
        mockMvc.perform(post("/applications/abc/cancel"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.length()').value(2))
                .andExpect(jsonPath('$.errorCode').value("BAD_REQUEST"))
                .andExpect(jsonPath('$.errorMessage').isNotEmpty())
    }
}
