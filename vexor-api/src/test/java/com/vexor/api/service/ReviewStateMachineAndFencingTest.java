package com.vexor.api.service;

import com.vexor.analysis.service.ForcePushFenceCoordinator;
import com.vexor.api.ratelimit.Bucket4jRateLimiter;
import com.vexor.domain.exception.IllegalStageTransitionException;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.repository.PipelineTelemetryRepository;
import com.vexor.domain.repository.PrReviewRepository;
import com.vexor.domain.service.ReviewStateMachine;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class ReviewStateMachineAndFencingTest {

    @Test
    @SuppressWarnings("unchecked")
    void enforcesStrictPipelineStateLifecycle() {
        ReviewStateMachine fsm = new ReviewStateMachine(
                mock(PrReviewRepository.class),
                mock(PipelineTelemetryRepository.class),
                mock(ObjectProvider.class)
        );

        assertThat(fsm.isTransitionAllowed(ReviewStage.QUEUED, ReviewStage.PARSING)).isTrue();
        assertThat(fsm.isTransitionAllowed(ReviewStage.PARSING, ReviewStage.SCANNING_STATIC)).isTrue();
        assertThat(fsm.isTransitionAllowed(ReviewStage.SCANNING_STATIC, ReviewStage.ANALYZING_AI)).isTrue();
        assertThat(fsm.isTransitionAllowed(ReviewStage.ANALYZING_AI, ReviewStage.PATCH_PROPOSED)).isTrue();
        assertThat(fsm.isTransitionAllowed(ReviewStage.PATCH_PROPOSED, ReviewStage.VERIFIED)).isTrue();

        assertThatThrownBy(() -> fsm.validateTransition(ReviewStage.QUEUED, ReviewStage.VERIFIED))
                .isInstanceOf(IllegalStageTransitionException.class);
    }

    @Test
    void tripsForcePushFenceAndEnforcesBucket4jRateLimit() {
        ForcePushFenceCoordinator fence = new ForcePushFenceCoordinator();
        UUID staleReviewId = UUID.randomUUID();
        fence.register(staleReviewId);
        assertThat(fence.isCancelled(staleReviewId)).isFalse();
        fence.cancel(staleReviewId);
        assertThat(fence.isCancelled(staleReviewId)).isTrue();

        Bucket4jRateLimiter limiter = new Bucket4jRateLimiter();
        limiter.consumeOrThrow("org/repo", 2);
        limiter.consumeOrThrow("org/repo", 2);
        assertThatThrownBy(() -> limiter.consumeOrThrow("org/repo", 2))
                .isInstanceOf(Bucket4jRateLimiter.RateLimitExceededException.class);
    }
}
