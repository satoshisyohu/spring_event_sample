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

/**
 * 申込みの取得を、リクエストからDBの参照まで通して確認する
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // 他のテストとDBを共有しない
        "spring.datasource.url=jdbc:h2:mem:application-form-get-it"
})
@AutoConfigureRestTestClient
class ApplicationFormGetApiIT {

    @Autowired
    private RestTestClient client;

    @Autowired
    private ApplicationFormJpaRepository repository;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }

    @Test
    void get_application_IT01_登録済みの申込みのIDとステータスと申込み日時を返す() {
        // DBで丸められないように、秒単位の日時にする
        var saved = repository.save(ApplicationFormEntity.apply(
                ApplicationStatus.APPLIED, "system", LocalDateTime.of(2026, 12, 27, 10, 15, 30)));

        client.get().uri("/applications/{applicationId}", saved.getId()).exchange()
                .expectStatus().isOk()
                .expectBody().json(
                        "{\"applicationId\":" + saved.getId()
                                + ",\"status\":\"APPLIED\",\"appliedAt\":\"2026-12-27T10:15:30\"}",
                        JsonCompareMode.STRICT);
    }

    @Test
    void get_application_IT02_未登録のIDなら404を返す() {
        var saved = repository.save(ApplicationFormEntity.apply(
                ApplicationStatus.APPLIED, "system", LocalDateTime.of(2026, 12, 27, 10, 15, 30)));

        client.get().uri("/applications/{applicationId}", saved.getId() + 1).exchange()
                .expectStatus().isNotFound()
                .expectBody().json(
                        "{\"errorCode\":\"APPLICATION_FORM_NOT_FOUND\",\"errorMessage\":\"申込みが見つかりません\"}",
                        JsonCompareMode.STRICT);
    }
}
