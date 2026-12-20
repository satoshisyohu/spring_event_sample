package com.example.springeventsample.stub;

import com.example.springeventsample.adapter.analysis.AnalysisClientConfig;
import com.example.springeventsample.adapter.analysis.RestApplicationFormAnalysisClient;
import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import com.example.springeventsample.service.ApplicationFormAnalysisClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class AnalysisStubControllerTest {

    @LocalServerPort
    private int port;

    @Test
    void 送信側が送った内容をスタブが受け付ける(CapturedOutput output) {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class,
                        HttpMessageConvertersAutoConfiguration.class, RestClientAutoConfiguration.class,
                        HttpServiceClientPropertiesAutoConfiguration.class, HttpServiceClientAutoConfiguration.class))
                .withPropertyValues("spring.http.serviceclient.analysis.base-url=http://localhost:" + port + "/stub",
                        "spring.http.serviceclient.analysis.connect-timeout=1s",
                        "spring.http.serviceclient.analysis.read-timeout=3s")
                .withUserConfiguration(AnalysisClientConfig.class, RestApplicationFormAnalysisClient.class)
                .run(context -> {
                    var now = LocalDateTime.now();
                    context.getBean(ApplicationFormAnalysisClient.class)
                            .requestAnalysis(new ApplicationForm(42L, ApplicationStatus.APPLIED, now, now));

                    assertThat(output).contains("分析の依頼を受け付けました applicationId=42, status=APPLIED, appliedAt=20");
                });
    }
}
