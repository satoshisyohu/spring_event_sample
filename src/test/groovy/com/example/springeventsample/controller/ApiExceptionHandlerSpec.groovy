package com.example.springeventsample.controller

import com.example.springeventsample.domain.applicationform.ApplicationFormUpdateConflictException
import com.example.springeventsample.service.ApplicationFormService
import org.spockframework.spring.SpringBean
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.servlet.MockMvc
import spock.lang.Specification

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * 業務の例外を、ステータスと共通の形式のレスポンスに変換することを確認する
 */
@WebMvcTest(ApplicationFormController)
class ApiExceptionHandlerSpec extends Specification {

    @Autowired
    MockMvc mockMvc

    @SpringBean
    ApplicationFormService applicationFormService = Mock()

    def "同時に更新された場合は、409とAPPLICATION_FORM_UPDATE_CONFLICTを返す"() {
        given:
        applicationFormService.cancel(1L) >> {
            throw new ApplicationFormUpdateConflictException(1L, new IllegalStateException("テスト用の競合"))
        }

        expect:
        mockMvc.perform(post("/applications/1/cancel"))
                .andExpect(status().isConflict())
                .andExpect(content().json(
                        '{"errorCode":"APPLICATION_FORM_UPDATE_CONFLICT","errorMessage":"申込みが同時に更新されました"}',
                        JsonCompareMode.STRICT))
    }
}
