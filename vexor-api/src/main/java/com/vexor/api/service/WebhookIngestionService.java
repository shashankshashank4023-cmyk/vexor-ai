package com.vexor.api.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vexor.analysis.service.ForcePushFenceCoordinator;
import com.vexor.api.ratelimit.Bucket4jRateLimiter;
import com.vexor.api.security.HmacSignatureVerifier;
import com.vexor.api.security.WebhookSecretCipher;
import com.vexor.domain.entity.MonitoredRepo;
import com.vexor.domain.entity.PrReview;
import com.vexor.domain.entity.TransactionalOutboxEvent;
import com.vexor.domain.exception.ResourceNotFoundException;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.repository.MonitoredRepoRepository;
import com.vexor.domain.repository.PrReviewRepository;
import com.vexor.domain.repository.TransactionalOutboxRepository;
import com.vexor.domain.service.ReviewStateMachine;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class WebhookIngestionService {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GitHubWebhookPayload(
            String action,
            @JsonProperty("number") Integer number,
            RepoNode repository,
            @JsonProperty("pull_request") PrNode pullRequest,
            String diff
    ) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record RepoNode(@JsonProperty("full_name") String fullName) {}
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record PrNode(Integer number, String title, UserNode user, HeadNode head, String diff) {}
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record UserNode(String login) {}
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record HeadNode(String sha) {}
    }

    public record WebhookAck(
            UUID reviewId,
            String deliveryId,
            String headSha,
            ReviewStage status,
            boolean deduplicated,
            int fencedPreviousWorkers
    ) {}

    private final ObjectMapper objectMapper;
    private final MonitoredRepoRepository repoRepository;
    private final PrReviewRepository prReviewRepository;
    private final TransactionalOutboxRepository outboxRepository;
    private final ReviewStateMachine stateMachine;
    private final WebhookSecretCipher secretCipher;
    private final HmacSignatureVerifier hmacVerifier;
    private final Bucket4jRateLimiter rateLimiter;
    private final ForcePushFenceCoordinator fenceCoordinator;
    private final Timer ingestionTimer;
    private final Counter forcePushFenceCounter;

    public WebhookIngestionService(
            ObjectMapper objectMapper,
            MonitoredRepoRepository repoRepository,
            PrReviewRepository prReviewRepository,
            TransactionalOutboxRepository outboxRepository,
            ReviewStateMachine stateMachine,
            WebhookSecretCipher secretCipher,
            HmacSignatureVerifier hmacVerifier,
            Bucket4jRateLimiter rateLimiter,
            ForcePushFenceCoordinator fenceCoordinator,
            MeterRegistry meterRegistry
    ) {
        this.objectMapper = objectMapper;
        this.repoRepository = repoRepository;
        this.prReviewRepository = prReviewRepository;
        this.outboxRepository = outboxRepository;
        this.stateMachine = stateMachine;
        this.secretCipher = secretCipher;
        this.hmacVerifier = hmacVerifier;
        this.rateLimiter = rateLimiter;
        this.fenceCoordinator = fenceCoordinator;
        this.ingestionTimer = Timer.builder("vexor.webhook.ingestion.latency")
                .description("Non-blocking webhook ingestion latency")
                .register(meterRegistry);
        this.forcePushFenceCounter = Counter.builder("vexor.webhook.force_push.fenced")
                .description("Number of stale in-flight reviews fenced on synchronize force-push")
                .register(meterRegistry);
    }

    @Transactional
    public WebhookAck ingest(byte[] rawPayload, String deliveryId, String signature256) {
        return ingestionTimer.record(() -> doIngest(rawPayload, deliveryId, signature256));
    }

    private WebhookAck doIngest(byte[] rawPayload, String deliveryId, String signature256) {
        if (deliveryId == null || deliveryId.isBlank()) {
            throw new IllegalArgumentException("Missing required X-GitHub-Delivery header");
        }
        String normalizedDelivery = deliveryId.trim();

        Optional<PrReview> duplicate = prReviewRepository.findByDeliveryId(normalizedDelivery);
        if (duplicate.isPresent()) {
            PrReview existing = duplicate.get();
            return new WebhookAck(existing.getId(), normalizedDelivery, existing.getHeadSha(),
                    existing.getStatus(), true, 0);
        }

        GitHubWebhookPayload payload = parse(rawPayload);
        if (payload.repository() == null || payload.repository().fullName() == null) {
            throw new IllegalArgumentException("Missing repository.full_name");
        }
        if (payload.pullRequest() == null || payload.pullRequest().head() == null || payload.pullRequest().head().sha() == null) {
            throw new IllegalArgumentException("Missing pull_request.head.sha");
        }

        String repoName = payload.repository().fullName().trim();
        MonitoredRepo repo = repoRepository.findByRepoFullNameAndActiveTrue(repoName)
                .orElseThrow(() -> new ResourceNotFoundException("Active repository not found: " + repoName));

        String rawSecret = secretCipher.decrypt(repo.getEncryptedWebhookSecret());
        hmacVerifier.verifyOrThrow(rawPayload, rawSecret, signature256);

        rateLimiter.consumeOrThrow(repoName, repo.getRateLimitRpm());

        int prNumber = payload.pullRequest().number() != null
                ? payload.pullRequest().number()
                : (payload.number() != null ? payload.number() : 0);
        String headSha = payload.pullRequest().head().sha().trim();

        // Force-Push Fencing: cancel stale in-flight workers on synchronize / newer head_sha
        List<PrReview> staleReviews = prReviewRepository.findActiveInFlightForPr(repo.getId(), prNumber, headSha);
        int fencedCount = 0;
        for (PrReview stale : staleReviews) {
            stale.markSupersededBy(headSha);
            prReviewRepository.save(stale);
            outboxRepository.cancelPendingForAggregate(stale.getId(), Instant.now());
            fenceCoordinator.cancel(stale.getId());
            fencedCount++;
            forcePushFenceCounter.increment();
        }

        String title = payload.pullRequest().title() != null ? payload.pullRequest().title() : "PR #" + prNumber;
        String author = payload.pullRequest().user() != null && payload.pullRequest().user().login() != null
                ? payload.pullRequest().user().login()
                : "unknown";
        String diff = payload.pullRequest().diff() != null ? payload.pullRequest().diff() : payload.diff();
        if (diff == null || diff.isBlank()) {
            throw new IllegalArgumentException("Empty pull request diff");
        }

        PrReview review = new PrReview(repo, normalizedDelivery, prNumber, title, author, headSha, diff);
        try {
            PrReview saved = prReviewRepository.saveAndFlush(review);
            stateMachine.recordInitialQueued(
                    saved,
                    null,
                    "Ingested delivery=%s headSha=%s (fenced=%d)".formatted(normalizedDelivery, headSha, fencedCount)
            );
            outboxRepository.save(new TransactionalOutboxEvent(
                    "PR_REVIEW",
                    saved.getId(),
                    "PR_ANALYSIS_REQUESTED",
                    headSha,
                    "{\"reviewId\":\"%s\",\"headSha\":\"%s\"}".formatted(saved.getId(), headSha)
            ));
            return new WebhookAck(saved.getId(), normalizedDelivery, headSha, saved.getStatus(), false, fencedCount);
        } catch (DataIntegrityViolationException ex) {
            PrReview raced = prReviewRepository.findByDeliveryId(normalizedDelivery).orElseThrow(() -> ex);
            return new WebhookAck(raced.getId(), normalizedDelivery, raced.getHeadSha(),
                    raced.getStatus(), true, 0);
        }
    }

    private GitHubWebhookPayload parse(byte[] rawPayload) {
        try {
            return objectMapper.readValue(rawPayload, GitHubWebhookPayload.class);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Invalid JSON webhook payload: " + ex.getMessage(), ex);
        }
    }
}
