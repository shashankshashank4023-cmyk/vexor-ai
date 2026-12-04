package com.vexor.api.service;

import com.vexor.api.security.SecurityComponents;
import com.vexor.domain.entity.PipelineTelemetryEvent;
import com.vexor.domain.entity.PrReview;
import com.vexor.domain.entity.TransactionalOutboxEvent;
import com.vexor.domain.entity.VulnerabilityFinding;
import com.vexor.domain.exception.ResourceNotFoundException;
import com.vexor.domain.exception.SegregationOfDutiesException;
import com.vexor.domain.model.FindingSeverity;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.repository.PipelineTelemetryRepository;
import com.vexor.domain.repository.PrReviewRepository;
import com.vexor.domain.repository.TransactionalOutboxRepository;
import com.vexor.domain.repository.VulnerabilityFindingRepository;
import com.vexor.domain.service.ReviewStateMachine;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ReviewWorkflowService {

    public record FindingView(
            UUID id,
            String filePath,
            String enclosingSymbol,
            int lineNumber,
            FindingSeverity severity,
            String cweId,
            String owaspCategory,
            double confidenceScore,
            boolean criticVerified,
            String criticNotes,
            String title,
            String explanation,
            String unifiedPatch,
            int riskWeight,
            boolean applied
    ) {}

    public record TelemetryView(
            UUID id,
            ReviewStage previousStage,
            ReviewStage newStage,
            long latencyMs,
            String message,
            Instant createdAt
    ) {}

    public record ReviewDetailView(
            UUID id,
            Long version,
            String deliveryId,
            String repoFullName,
            int prNumber,
            String prTitle,
            String authorHandle,
            String headSha,
            boolean superseded,
            ReviewStage status,
            Integer securityScore,
            Integer riskScore,
            String executiveSummary,
            String rawDiff,
            List<FindingView> findings,
            List<TelemetryView> telemetry,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record ReviewSummaryView(
            UUID id,
            String repoFullName,
            int prNumber,
            String prTitle,
            String authorHandle,
            String headSha,
            boolean superseded,
            ReviewStage status,
            Integer securityScore,
            Integer riskScore,
            int findingsCount,
            Instant createdAt
    ) {}

    private final PrReviewRepository prReviewRepository;
    private final VulnerabilityFindingRepository findingRepository;
    private final PipelineTelemetryRepository telemetryRepository;
    private final TransactionalOutboxRepository outboxRepository;
    private final ReviewStateMachine stateMachine;

    public ReviewWorkflowService(
            PrReviewRepository prReviewRepository,
            VulnerabilityFindingRepository findingRepository,
            PipelineTelemetryRepository telemetryRepository,
            TransactionalOutboxRepository outboxRepository,
            ReviewStateMachine stateMachine
    ) {
        this.prReviewRepository = prReviewRepository;
        this.findingRepository = findingRepository;
        this.telemetryRepository = telemetryRepository;
        this.outboxRepository = outboxRepository;
        this.stateMachine = stateMachine;
    }

    @Transactional
    public ReviewDetailView submitSandbox(
            String title,
            String rawDiff,
            SecurityComponents.VexorPrincipal principal
    ) {
        String deliveryId = "sandbox-" + UUID.randomUUID();
        String headSha = UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        PrReview review = new PrReview(
                null,
                deliveryId,
                0,
                (title == null || title.isBlank()) ? "Interactive Sandbox Review" : title.trim(),
                principal.getGithubUsername(),
                headSha,
                rawDiff
        );
        PrReview saved = prReviewRepository.saveAndFlush(review);
        stateMachine.recordInitialQueued(saved, principal.getId(), "Queued interactive sandbox diff via transactional outbox");
        outboxRepository.save(new TransactionalOutboxEvent(
                "PR_REVIEW",
                saved.getId(),
                "SANDBOX_ANALYSIS_REQUESTED",
                headSha,
                "{\"reviewId\":\"%s\"}".formatted(saved.getId())
        ));
        return toDetailView(saved, telemetryRepository.findByPrReviewIdOrderByCreatedAtAsc(saved.getId()));
    }

    @Transactional(readOnly = true)
    public Page<ReviewSummaryView> listReviews(ReviewStage stage, Pageable pageable) {
        Page<PrReview> page = stage == null
                ? prReviewRepository.findAllByOrderByCreatedAtDesc(pageable)
                : prReviewRepository.findByStatusOrderByCreatedAtDesc(stage, pageable);
        return page.map(r -> new ReviewSummaryView(
                r.getId(),
                r.getRepository() != null ? r.getRepository().getRepoFullName() : "sandbox",
                r.getPrNumber(),
                r.getPrTitle(),
                r.getAuthorHandle(),
                r.getHeadSha(),
                r.isSuperseded(),
                r.getStatus(),
                r.getSecurityScore(),
                r.getRiskScore(),
                r.getFindings().size(),
                r.getCreatedAt()
        ));
    }

    @Transactional(readOnly = true)
    public ReviewDetailView getReview(UUID id) {
        PrReview review = prReviewRepository.findByIdWithDetails(id)
                .orElseThrow(() -> new ResourceNotFoundException("PR review not found: " + id));
        return toDetailView(review, telemetryRepository.findByPrReviewIdOrderByCreatedAtAsc(id));
    }

    public record DashboardMetricsView(
            long totalPrsAudited,
            long criticalFindings,
            double averageSecurityScore,
            double overrideRatePercent,
            long activePipelineCount
    ) {}

    /**
     * Interactive Fix Simulator endpoint: toggles patch simulation on a finding
     * and dynamically recalculates the PR's real-time Risk Score and Security Score.
     */
    @Transactional
    public ReviewDetailView togglePatchSimulation(UUID reviewId, UUID findingId, boolean applied) {
        PrReview review = prReviewRepository.findByIdWithDetails(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("PR review not found: " + reviewId));

        VulnerabilityFinding target = findingRepository.findById(findingId)
                .filter(f -> f.getPrReview().getId().equals(reviewId))
                .orElseThrow(() -> new ResourceNotFoundException("Finding not found: " + findingId));

        target.setApplied(applied);
        findingRepository.save(target);

        int remainingRisk = review.getFindings().stream()
                .filter(f -> !f.isApplied())
                .mapToInt(VulnerabilityFinding::getRiskWeight)
                .sum();
        int boundedRisk = Math.min(100, Math.max(0, remainingRisk));
        review.setRiskScore(boundedRisk);
        review.setSecurityScore(100 - boundedRisk);
        PrReview saved = prReviewRepository.save(review);

        return toDetailView(saved, telemetryRepository.findByPrReviewIdOrderByCreatedAtAsc(reviewId));
    }

    /**
     * Governance override by an independent {@code SECURITY_REVIEWER}, enforcing
     * strict Segregation of Duties ({@code authorHandle != reviewer.githubUsername}).
     */
    @Transactional
    public ReviewDetailView overrideReview(
            UUID reviewId,
            String justification,
            SecurityComponents.VexorPrincipal reviewer
    ) {
        PrReview review = prReviewRepository.findByIdWithDetails(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("PR review not found: " + reviewId));

        if (review.getAuthorHandle().equalsIgnoreCase(reviewer.getGithubUsername())) {
            throw new SegregationOfDutiesException(
                    "Segregation of duties violation: PR author '%s' cannot override their own review"
                            .formatted(reviewer.getGithubUsername())
            );
        }

        PrReview updated = stateMachine.transition(
                review,
                ReviewStage.OVERRIDDEN,
                reviewer.getId(),
                0L,
                "Security Reviewer Override: " + justification.trim()
        );
        return toDetailView(updated, telemetryRepository.findByPrReviewIdOrderByCreatedAtAsc(reviewId));
    }

    @Transactional(readOnly = true)
    public DashboardMetricsView getMetrics() {
        long total = prReviewRepository.count();
        long critical = findingRepository.countBySeverity(FindingSeverity.CRITICAL);
        long overridden = prReviewRepository.countByStatus(ReviewStage.OVERRIDDEN);
        long verified = prReviewRepository.countByStatus(ReviewStage.VERIFIED);
        long active = total - verified - overridden - prReviewRepository.countByStatus(ReviewStage.FAILED);
        double avgScore = prReviewRepository.averageSecurityScore();

        long denom = overridden + verified;
        double overrideRate = denom == 0 ? 0.0 : Math.round((overridden * 1000.0) / denom) / 10.0;
        return new DashboardMetricsView(
                total,
                critical,
                Math.round(avgScore * 10.0) / 10.0,
                overrideRate,
                Math.max(0L, active)
        );
    }

    private ReviewDetailView toDetailView(PrReview r, List<PipelineTelemetryEvent> events) {
        return new ReviewDetailView(
                r.getId(),
                r.getVersion(),
                r.getDeliveryId(),
                r.getRepository() != null ? r.getRepository().getRepoFullName() : "sandbox",
                r.getPrNumber(),
                r.getPrTitle(),
                r.getAuthorHandle(),
                r.getHeadSha(),
                r.isSuperseded(),
                r.getStatus(),
                r.getSecurityScore(),
                r.getRiskScore(),
                r.getExecutiveSummary(),
                r.getRawDiff(),
                r.getFindings().stream().map(f -> new FindingView(
                        f.getId(),
                        f.getFilePath(),
                        f.getEnclosingSymbol(),
                        f.getLineNumber(),
                        f.getSeverity(),
                        f.getCweId(),
                        f.getOwaspCategory(),
                        f.getConfidenceScore(),
                        f.isCriticVerified(),
                        f.getCriticNotes(),
                        f.getTitle(),
                        f.getExplanation(),
                        f.getUnifiedPatch(),
                        f.getRiskWeight(),
                        f.isApplied()
                )).toList(),
                events.stream().map(e -> new TelemetryView(
                        e.getId(),
                        e.getPreviousStage(),
                        e.getNewStage(),
                        e.getLatencyMs(),
                        e.getMessage(),
                        e.getCreatedAt()
                )).toList(),
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }
}
