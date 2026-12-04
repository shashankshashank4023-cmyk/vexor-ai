package com.vexor.domain.entity;

import com.vexor.domain.model.ReviewStage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "pipeline_telemetry_events")
public class PipelineTelemetryEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pr_review_id", nullable = false, updatable = false)
    private PrReview prReview;

    @Column(name = "actor_id", updatable = false)
    private UUID actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_stage", length = 32, updatable = false)
    private ReviewStage previousStage;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_stage", nullable = false, length = 32, updatable = false)
    private ReviewStage newStage;

    @Column(name = "latency_ms", nullable = false, updatable = false)
    private long latencyMs;

    @Column(name = "message", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String message;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PipelineTelemetryEvent() {}

    public PipelineTelemetryEvent(
            PrReview prReview,
            UUID actorId,
            ReviewStage previousStage,
            ReviewStage newStage,
            long latencyMs,
            String message
    ) {
        this.prReview = prReview;
        this.actorId = actorId;
        this.previousStage = previousStage;
        this.newStage = newStage;
        this.latencyMs = latencyMs;
        this.message = message;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public PrReview getPrReview() { return prReview; }
    public UUID getActorId() { return actorId; }
    public ReviewStage getPreviousStage() { return previousStage; }
    public ReviewStage getNewStage() { return newStage; }
    public long getLatencyMs() { return latencyMs; }
    public String getMessage() { return message; }
    public Instant getCreatedAt() { return createdAt; }
}
