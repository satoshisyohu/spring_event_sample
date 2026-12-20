package com.example.springeventsample.adapter.repository;

import com.example.springeventsample.adapter.entity.ApplicationFormEntity;
import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.domain.applicationform.ApplicationFormRepository;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * 申込みをDBに保存する。JPAのEntityは、adapter パッケージの外に渡さない
 */
@Repository
@RequiredArgsConstructor
public class ApplicationFormRepositoryImpl implements ApplicationFormRepository {

    private final ApplicationFormJpaRepository jpaRepository;

    @Override
    public ApplicationForm register(ApplicationStatus status, String operator, LocalDateTime now) {
        return toDomain(jpaRepository.save(ApplicationFormEntity.apply(status, operator, now)));
    }

    private static ApplicationForm toDomain(ApplicationFormEntity entity) {
        return new ApplicationForm(
                entity.getId(), entity.getStatus(), entity.getAppliedAt(), entity.getUpdatedAt());
    }
}
