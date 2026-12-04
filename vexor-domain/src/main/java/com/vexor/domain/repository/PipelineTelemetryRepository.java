package com.vexor.domain.repository;

import com.vexor.domain.entity.PipelineTelemetryEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PipelineTelemetryRepository extends JpaRepository<PipelineTelemetryEvent, UUID> {
    List<PipelineTelemetryEvent> findByPrReviewIdOrderByCreatedAtAsc(UUID prReviewId);
}
