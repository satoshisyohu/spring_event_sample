package com.example.springeventsample.adapter.repository;

import com.example.springeventsample.adapter.entity.ApplicationFormEntity;
import com.example.springeventsample.domain.applicationform.ApplicationForm;
import com.example.springeventsample.domain.applicationform.ApplicationFormRepository;
import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 申込みをDBに保存する。JPAのEntityは、adapter パッケージの外に渡さない
 */
@Repository
@RequiredArgsConstructor
public class ApplicationFormRepositoryImpl implements ApplicationFormRepository {

    private final ApplicationFormJpaRepository jpaRepository;

    @Override
    public ApplicationForm register(
            @NotNull final ApplicationStatus status,
            @NotNull final String operator,
            @NotNull final LocalDateTime now) {
        return toDomain(jpaRepository.save(ApplicationFormEntity.apply(status, operator, now)));
    }

    @Override
    public Optional<ApplicationForm> findById(@NotNull final Long id) {
        return jpaRepository.findById(id).map(ApplicationFormRepositoryImpl::toDomain);
    }

    private static ApplicationForm toDomain(@NotNull final ApplicationFormEntity entity) {
        return new ApplicationForm(
                entity.getId(), entity.getStatus(), entity.getAppliedAt(), entity.getUpdatedAt());
    }
}
