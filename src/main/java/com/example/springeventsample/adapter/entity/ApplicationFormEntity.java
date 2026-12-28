package com.example.springeventsample.adapter.entity;

import com.example.springeventsample.domain.applicationform.ApplicationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "application_form")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ApplicationFormEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 申込みステータス
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApplicationStatus status;

    // 申込み日時
    @Column(nullable = false)
    private LocalDateTime appliedAt;

    // 登録日時
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    // 登録者
    @Column(nullable = false, updatable = false)
    private String createdBy;

    // 更新日時
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    // 更新者
    @Column(nullable = false)
    private String updatedBy;

    // 楽観ロックのバージョン
    @Version
    private Long version;

    /**
     * 申込み受付時のレコードを生成する
     */
    public static ApplicationFormEntity apply(
            @NotNull final ApplicationStatus status,
            @NotNull final String operator,
            @NotNull final LocalDateTime now) {
        var entity = new ApplicationFormEntity();
        entity.status = status;
        entity.appliedAt = now;
        entity.createdAt = now;
        entity.createdBy = operator;
        entity.updatedAt = now;
        entity.updatedBy = operator;
        return entity;
    }

    /**
     * ステータスと、更新日時・更新者を変える
     */
    public void changeStatus(
            @NotNull final ApplicationStatus status,
            @NotNull final String operator,
            @NotNull final LocalDateTime now) {
        this.status = status;
        this.updatedAt = now;
        this.updatedBy = operator;
    }
}
