package com.example.springeventsample.adapter.repository;

import com.example.springeventsample.adapter.entity.ApplicationFormEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApplicationFormJpaRepository extends JpaRepository<ApplicationFormEntity, Long> {
}
