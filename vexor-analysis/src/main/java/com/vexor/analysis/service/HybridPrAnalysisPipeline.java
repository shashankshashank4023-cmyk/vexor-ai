package com.vexor.analysis.service;

import com.vexor.analysis.ai.StructuredAiAuditEngine;
import com.vexor.analysis.model.CandidateFinding;
import com.vexor.analysis.parser.UnifiedDiffAstParser;
import com.vexor.analysis.rag.RagKnowledgeService;
import com.vexor.analysis.scanner.ShannonEntropySecretScanner;
import com.vexor.domain.entity.PrReview;
import com.vexor.domain.entity.SecurityKnowledgeEntry;
import com.vexor.domain.entity.VulnerabilityFinding;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.repository.PrReviewRepository;
import com.vexor.domain.service.ReviewStateMachine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;

/**
 * Executes the deterministic multi-stage pipeline:
 * {@code QUEUED -> PARSING -> SCANNING_STATIC -> ANALYZING_AI -> PATCH_PROPOSED -> VERIFIED | FAILED}.
 */
@Service
public class HybridPrAnalysisPipeline {

    private static final Logger log = LoggerFactory.getLogger(HybridPrAnalysisPipeline.class);

    private final PrReviewRepository prReviewRepository;
    private final ReviewStateMachine stateMachine;
    private final UnifiedDiffAstParser diffParser;
    private final ShannonEntropySecretScanner secretScanner;
    private final RagKnowledgeService ragService;
    private final StructuredAiAuditEngine aiEngine;
    private final ForcePushFenceCoordinator fenceCoordinator;
    private final TransactionTemplate transactionTemplate;

    public HybridPrAnalysisPipeline(
            PrReviewRepository prReviewRepository,
            ReviewStateMachine stateMachine,
            UnifiedDiffAstParser diffParser,
            ShannonEntropySecretScanner secretScanner,
            RagKnowledgeService ragService,
            StructuredAiAuditEngine aiEngine,
            ForcePushFenceCoordinator fenceCoordinator,
            TransactionTemplate transactionTemplate
    ) {
        this.prReviewRepository = prReviewRepository;
        this.stateMachine = stateMachine;
        this.diffParser = diffParser;
        this.secretScanner = secretScanner;
        this.ragService = ragService;
        this.aiEngine = aiEngine;
        this.fenceCoordinator = fenceCoordinator;
        this.transactionTemplate = transactionTemplate;
    }

    public void execute(UUID reviewId, String expectedHeadSha) {
        fenceCoordinator.register(reviewId);
        try {
            assertNotFenced(reviewId, expectedHeadSha);

            long parseStart = System.currentTimeMillis();
            PrReview parsingReview = stateMachine.transition(
                    reviewId, ReviewStage.PARSING, null, 0L,
                    "Parsing unified Git diff and mapping AST symbols"
            );
            UnifiedDiffAstParser.ParsedDiff parsedDiff = diffParser.parse(parsingReview.getRawDiff());
            long parseMs = System.currentTimeMillis() - parseStart;

            assertNotFenced(reviewId, expectedHeadSha);

            long scanStart = System.currentTimeMillis();
            stateMachine.transition(
                    reviewId, ReviewStage.SCANNING_STATIC, null, parseMs,
                    "Parsed %d added lines (%d low-risk files skipped); scanning regex + Shannon entropy"
                            .formatted(parsedDiff.addedLines().size(), parsedDiff.skippedLowRiskFiles().size())
            );
            List<CandidateFinding> staticFindings = secretScanner.scan(parsedDiff);
            long scanMs = System.currentTimeMillis() - scanStart;

            assertNotFenced(reviewId, expectedHeadSha);

            if (parsedDiff.addedLines().isEmpty()) {
                commitCleanResult(reviewId, scanMs, "Only low-risk files modified; verified cleanly.");
                return;
            }

            long aiStart = System.currentTimeMillis();
            stateMachine.transition(
                    reviewId, ReviewStage.ANALYZING_AI, null, scanMs,
                    "Fast-path found %d issue(s); querying pgvector CWE/OWASP RAG and Spring AI"
                            .formatted(staticFindings.size())
            );

            List<SecurityKnowledgeEntry> ragContext = ragService.retrieveTopContext(parsedDiff.toPromptView(), 5);
            StructuredAiAuditEngine.AiEngineResult aiResult = aiEngine.analyzeWithCriticLoop(
                    parsingReview.getPrTitle(),
                    parsedDiff,
                    staticFindings,
                    ragContext
            );
            long aiMs = System.currentTimeMillis() - aiStart;

            assertNotFenced(reviewId, expectedHeadSha);

            List<CandidateFinding> merged = mergeFindings(staticFindings, aiResult.findings());
            commitFindingsAndVerify(reviewId, expectedHeadSha, merged, aiResult.executiveSummary(), aiMs);
        } catch (CancellationException fenced) {
            log.info("Aborted stale analysis worker for PR review {} (headSha={}): {}",
                    reviewId, expectedHeadSha, fenced.getMessage());
            safeMarkFailed(reviewId, "Cancelled by force-push fence: " + fenced.getMessage());
        } catch (Exception ex) {
            log.error("Pipeline failed for PR review {}: {}", reviewId, ex.getMessage(), ex);
            safeMarkFailed(reviewId, "Pipeline failure: " + ex.getMessage());
        } finally {
            fenceCoordinator.clear(reviewId);
        }
    }

    private void commitCleanResult(UUID reviewId, long latencyMs, String summary) {
        transactionTemplate.executeWithoutResult(status -> {
            PrReview review = prReviewRepository.findByIdWithDetails(reviewId).orElseThrow();
            review.setSecurityScore(100);
            review.setRiskScore(0);
            review.setExecutiveSummary(summary);
            stateMachine.transition(review, ReviewStage.VERIFIED, null, latencyMs, summary);
        });
    }

    private void commitFindingsAndVerify(
            UUID reviewId,
            String expectedHeadSha,
            List<CandidateFinding> findings,
            String executiveSummary,
            long aiMs
    ) {
        transactionTemplate.executeWithoutResult(status -> {
            assertNotFenced(reviewId, expectedHeadSha);
            PrReview review = prReviewRepository.findByIdWithDetails(reviewId).orElseThrow();

            review.clearFindings();
            int totalRisk = 0;
            for (CandidateFinding f : findings) {
                int weight = f.severity().getDefaultRiskWeight();
                totalRisk += weight;
                review.addFinding(new VulnerabilityFinding(
                        f.filePath(),
                        f.enclosingSymbol(),
                        Math.max(1, f.lineNumber()),
                        f.severity(),
                        f.cweId(),
                        f.owaspCategory(),
                        f.confidenceScore(),
                        f.criticVerified(),
                        f.criticNotes(),
                        f.title(),
                        f.explanation(),
                        f.unifiedPatch(),
                        weight
                ));
            }

            int riskScore = Math.min(100, totalRisk);
            int securityScore = Math.max(0, 100 - riskScore);
            review.setRiskScore(riskScore);
            review.setSecurityScore(securityScore);
            review.setExecutiveSummary(executiveSummary);

            if (!findings.isEmpty()) {
                stateMachine.transition(
                        review,
                        ReviewStage.PATCH_PROPOSED,
                        null,
                        aiMs,
                        "Proposed %d git-apply remediation patch(es) (risk=%d, securityScore=%d)"
                                .formatted(findings.size(), riskScore, securityScore)
                );
            }

            stateMachine.transition(
                    review,
                    ReviewStage.VERIFIED,
                    null,
                    0L,
                    "Pipeline verification finalized (findings=%d, risk=%d, securityScore=%d)"
                            .formatted(findings.size(), riskScore, securityScore)
            );
        });
    }

    private void assertNotFenced(UUID reviewId, String expectedHeadSha) {
        if (fenceCoordinator.isCancelled(reviewId)) {
            throw new CancellationException("In-memory cancellation fence tripped for " + expectedHeadSha);
        }
        PrReview fresh = prReviewRepository.findById(reviewId).orElse(null);
        if (fresh == null || fresh.isSuperseded() || !fresh.getHeadSha().equals(expectedHeadSha)) {
            throw new CancellationException("Review superseded by newer head_sha");
        }
    }

    private void safeMarkFailed(UUID reviewId, String reason) {
        try {
            PrReview current = prReviewRepository.findById(reviewId).orElse(null);
            if (current != null && !current.getStatus().isTerminal()) {
                stateMachine.transition(current, ReviewStage.FAILED, null, 0L, reason);
            }
        } catch (Exception ignored) {
            // Avoid masking original failure
        }
    }

    private static List<CandidateFinding> mergeFindings(
            List<CandidateFinding> staticHits,
            List<CandidateFinding> aiHits
    ) {
        Map<String, CandidateFinding> deduped = new LinkedHashMap<>();
        for (CandidateFinding f : staticHits) {
            deduped.put(f.filePath() + ":" + f.lineNumber() + ":" + f.cweId(), f);
        }
        for (CandidateFinding f : aiHits) {
            String key = f.filePath() + ":" + f.lineNumber() + ":" + f.cweId();
            deduped.merge(key, f, (a, b) -> a.severity().ordinal() >= b.severity().ordinal() ? a : b);
        }
        return new ArrayList<>(deduped.values());
    }
}
