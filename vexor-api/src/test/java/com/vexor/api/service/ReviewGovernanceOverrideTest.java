package com.vexor.api.service;

import com.vexor.api.security.SecurityComponents;
import com.vexor.domain.entity.PrReview;
import com.vexor.domain.entity.UserAccount;
import com.vexor.domain.exception.SegregationOfDutiesException;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.model.UserRole;
import com.vexor.domain.repository.PipelineTelemetryRepository;
import com.vexor.domain.repository.PrReviewRepository;
import com.vexor.domain.repository.TransactionalOutboxRepository;
import com.vexor.domain.repository.VulnerabilityFindingRepository;
import com.vexor.domain.service.ReviewStateMachine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReviewGovernanceOverrideTest {

    @Test
    void blocksSelfOverrideWhenReviewerAuthoredThePr() {
        PrReviewRepository reviewRepo = mock(PrReviewRepository.class);
        ReviewStateMachine stateMachine = mock(ReviewStateMachine.class);
        ReviewWorkflowService service = new ReviewWorkflowService(
                reviewRepo,
                mock(VulnerabilityFindingRepository.class),
                mock(PipelineTelemetryRepository.class),
                mock(TransactionalOutboxRepository.class),
                stateMachine
        );

        UUID id = UUID.randomUUID();
        PrReview review = new PrReview(null, "del-1", 42, "Fix", "Maya-Sec", "sha1", "+x");
        review.setStatus(ReviewStage.VERIFIED);

        SecurityComponents.VexorPrincipal selfReviewer = new SecurityComponents.VexorPrincipal(
                new UserAccount("reviewer@vexor.dev", "hash", "maya-sec", UserRole.SECURITY_REVIEWER)
        );
        when(reviewRepo.findByIdWithDetails(id)).thenReturn(Optional.of(review));

        assertThatThrownBy(() -> service.overrideReview(id, "Self approval attempt", selfReviewer))
                .isInstanceOf(SegregationOfDutiesException.class);
        verify(stateMachine, never()).transition(any(PrReview.class), any(), any(), anyLong(), any());
    }

    @Test
    void allowsIndependentSecurityReviewerToOverride() {
        PrReviewRepository reviewRepo = mock(PrReviewRepository.class);
        PipelineTelemetryRepository telemetryRepo = mock(PipelineTelemetryRepository.class);
        ReviewStateMachine stateMachine = mock(ReviewStateMachine.class);
        ReviewWorkflowService service = new ReviewWorkflowService(
                reviewRepo,
                mock(VulnerabilityFindingRepository.class),
                telemetryRepo,
                mock(TransactionalOutboxRepository.class),
                stateMachine
        );

        UUID id = UUID.randomUUID();
        PrReview review = new PrReview(null, "del-1", 42, "Fix", "alex-dev", "sha1", "+x");
        review.setStatus(ReviewStage.VERIFIED);

        SecurityComponents.VexorPrincipal reviewer = new SecurityComponents.VexorPrincipal(
                new UserAccount("reviewer@vexor.dev", "hash", "maya-sec", UserRole.SECURITY_REVIEWER)
        );
        when(reviewRepo.findByIdWithDetails(id)).thenReturn(Optional.of(review));
        when(telemetryRepo.findByPrReviewIdOrderByCreatedAtAsc(id)).thenReturn(List.of());
        when(stateMachine.transition(eq(review), eq(ReviewStage.OVERRIDDEN), any(), eq(0L), any()))
                .thenAnswer(inv -> {
                    review.setStatus(ReviewStage.OVERRIDDEN);
                    return review;
                });

        ReviewWorkflowService.ReviewDetailView res =
                service.overrideReview(id, "Compensating WAF verified in SEC-102", reviewer);
        assertThat(res.status()).isEqualTo(ReviewStage.OVERRIDDEN);
    }
}
