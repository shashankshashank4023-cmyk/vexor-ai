package com.vexor.domain.service;

import com.vexor.domain.entity.PipelineTelemetryEvent;
import com.vexor.domain.entity.PrReview;
import com.vexor.domain.exception.IllegalStageTransitionException;
import com.vexor.domain.exception.ResourceNotFoundException;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.repository.PipelineTelemetryRepository;
import com.vexor.domain.repository.PrReviewRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Deterministic finite state machine enforcing:
 * QUEUED -> PARSING -> SCANNING_STATIC -> ANALYZING_AI -> PATCH_PROPOSED -> VERIFIED / FAILED.
 * Guarded by JPA {@code @Version} optimistic locking and atomic append-only telemetry persistence.
 */
@Service
public class ReviewStateMachine {

    private static final Map<ReviewStage, Set<ReviewStage>> ALLOWED_TRANSITIONS;

    static {
        Map<ReviewStage, Set<ReviewStage>> transitions = new EnumMap<>(ReviewStage.class);
        transitions.put(ReviewStage.QUEUED, EnumSet.of(ReviewStage.PARSING, ReviewStage.FAILED));
        transitions.put(ReviewStage.PARSING, EnumSet.of(ReviewStage.SCANNING_STATIC, ReviewStage.FAILED));
        transitions.put(ReviewStage.SCANNING_STATIC, EnumSet.of(
                ReviewStage.ANALYZING_AI,
                ReviewStage.VERIFIED,
                ReviewStage.FAILED
        ));
        transitions.put(ReviewStage.ANALYZING_AI, EnumSet.of(
                ReviewStage.PATCH_PROPOSED,
                ReviewStage.VERIFIED,
                ReviewStage.FAILED
        ));
        transitions.put(ReviewStage.PATCH_PROPOSED, EnumSet.of(
                ReviewStage.VERIFIED,
                ReviewStage.OVERRIDDEN,
                ReviewStage.FAILED
        ));
        transitions.put(ReviewStage.VERIFIED, EnumSet.of(ReviewStage.OVERRIDDEN));
        transitions.put(ReviewStage.OVERRIDDEN, EnumSet.noneOf(ReviewStage.class));
        transitions.put(ReviewStage.FAILED, EnumSet.noneOf(ReviewStage.class));
        ALLOWED_TRANSITIONS = Map.copyOf(transitions);
    }

    private final PrReviewRepository prReviewRepository;
    private final PipelineTelemetryRepository telemetryRepository;
    private final ObjectProvider<TelemetryBroadcastListener> broadcastListeners;

    public ReviewStateMachine(
            PrReviewRepository prReviewRepository,
            PipelineTelemetryRepository telemetryRepository,
            ObjectProvider<TelemetryBroadcastListener> broadcastListeners
    ) {
        this.prReviewRepository = prReviewRepository;
        this.telemetryRepository = telemetryRepository;
        this.broadcastListeners = broadcastListeners;
    }

    public boolean isTransitionAllowed(ReviewStage current, ReviewStage target) {
        if (current == null || target == null) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(current, Set.of()).contains(target);
    }

    public void validateTransition(ReviewStage current, ReviewStage target) {
        if (!isTransitionAllowed(current, target)) {
            throw new IllegalStageTransitionException(current, target);
        }
    }

    @Transactional
    public PrReview transition(
            UUID reviewId,
            ReviewStage targetStage,
            UUID actorId,
            long stageLatencyMs,
            String message
    ) {
        PrReview review = prReviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("PR review not found: " + reviewId));
        return transition(review, targetStage, actorId, stageLatencyMs, message);
    }

    @Transactional
    public PrReview transition(
            PrReview review,
            ReviewStage targetStage,
            UUID actorId,
            long stageLatencyMs,
            String message
    ) {
        Objects.requireNonNull(review, "review must not be null");
        Objects.requireNonNull(targetStage, "targetStage must not be null");

        ReviewStage previous = review.getStatus();
        validateTransition(previous, targetStage);

        review.setStatus(targetStage);
        PrReview saved = prReviewRepository.saveAndFlush(review);

        PipelineTelemetryEvent event = telemetryRepository.save(new PipelineTelemetryEvent(
                saved,
                actorId,
                previous,
                targetStage,
                Math.max(0L, stageLatencyMs),
                message
        ));

        emitAfterCommit(event);
        return saved;
    }

    @Transactional
    public void recordInitialQueued(PrReview review, UUID actorId, String message) {
        PipelineTelemetryEvent event = telemetryRepository.save(new PipelineTelemetryEvent(
                review,
                actorId,
                null,
                ReviewStage.QUEUED,
                0L,
                message
        ));
        emitAfterCommit(event);
    }

    private void emitAfterCommit(PipelineTelemetryEvent event) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    broadcastListeners.orderedStream().forEach(l -> l.onStageTransition(event));
                }
            });
        } else {
            broadcastListeners.orderedStream().forEach(l -> l.onStageTransition(event));
        }
    }
}
