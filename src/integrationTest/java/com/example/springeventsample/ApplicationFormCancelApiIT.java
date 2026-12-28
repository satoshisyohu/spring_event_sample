package com.example.springeventsample;

import com.example.springeventsample.adapter.entity.ApplicationFormEntity;
import com.example.springeventsample.adapter.repository.ApplicationFormJpaRepository;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 申込みの取り消しを、リクエストからDBの更新まで通して確認する
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // 他のテストとDBを共有しない
        "spring.datasource.url=jdbc:h2:mem:application-form-cancel-it"
})
@AutoConfigureRestTestClient
class ApplicationFormCancelApiIT {

    private static final LocalDateTime APPLIED_AT = LocalDateTime.of(2026, 12, 27, 10, 15, 30);

    @Autowired
    private RestTestClient client;

    @Autowired
    private ApplicationFormJpaRepository repository;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }

    @Test
    void cancel_application_IT01_受け付け済みの申込みを取り消すとCANCELLEDを返しDBも更新される() {
        var saved = repository.save(ApplicationFormEntity.apply(ApplicationStatus.APPLIED, "system", APPLIED_AT));

        client.post().uri("/applications/{applicationId}/cancel", saved.getId()).exchange()
                .expectStatus().isOk()
                .expectBody().json(
                        "{\"applicationId\":" + saved.getId() + ",\"status\":\"CANCELLED\"}",
                        JsonCompareMode.STRICT);

        assertThat(repository.findById(saved.getId()))
                .hasValueSatisfying(entity -> assertThat(entity.getStatus()).isEqualTo(ApplicationStatus.CANCELLED));
    }

    @Test
    void cancel_application_IT02_未登録のIDなら404を返す() {
        var saved = repository.save(ApplicationFormEntity.apply(ApplicationStatus.APPLIED, "system", APPLIED_AT));

        client.post().uri("/applications/{applicationId}/cancel", saved.getId() + 1).exchange()
                .expectStatus().isNotFound()
                .expectBody().json(
                        "{\"errorCode\":\"APPLICATION_FORM_NOT_FOUND\",\"errorMessage\":\"申込みが見つかりません\"}",
                        JsonCompareMode.STRICT);
    }

    @Test
    void cancel_application_IT03_却下済みの申込みなら409を返しDBのステータスは変わらない() {
        var saved = repository.save(ApplicationFormEntity.apply(ApplicationStatus.REJECTED, "system", APPLIED_AT));

        client.post().uri("/applications/{applicationId}/cancel", saved.getId()).exchange()
                .expectStatus().isEqualTo(409)
                .expectBody().json(
                        "{\"errorCode\":\"APPLICATION_FORM_NOT_CANCELLABLE\",\"errorMessage\":\"取り消せない状態の申込みです\"}",
                        JsonCompareMode.STRICT);

        assertThat(repository.findById(saved.getId()))
                .hasValueSatisfying(entity -> assertThat(entity.getStatus()).isEqualTo(ApplicationStatus.REJECTED));
    }
}
