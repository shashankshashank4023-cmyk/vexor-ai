package com.vexor.domain.repository;

import com.vexor.domain.entity.MonitoredRepo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface MonitoredRepoRepository extends JpaRepository<MonitoredRepo, UUID> {
    Optional<MonitoredRepo> findByRepoFullNameAndActiveTrue(String repoFullName);
    boolean existsByRepoFullName(String repoFullName);
}
