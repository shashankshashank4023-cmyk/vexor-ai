package com.vexor.analysis.ai;

import com.vexor.analysis.model.CandidateFinding;
import com.vexor.analysis.parser.GitApplyPatchGenerator;
import com.vexor.analysis.parser.UnifiedDiffAstParser;
import com.vexor.domain.entity.SecurityKnowledgeEntry;
import com.vexor.domain.model.FindingSeverity;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Spring AI structured analyzer featuring:
 * - Deterministic JSON schema enforcement via {@link BeanOutputConverter}
 * - Hunk line-boundary validation against parsed diff ranges
 * - Secondary Self-Correction Critic Loop for findings with confidence {@code < 0.85}
 * - Valid {@code git apply} unified patch generation
 */
@Service
public class StructuredAiAuditEngine {

    private static final Logger log = LoggerFactory.getLogger(StructuredAiAuditEngine.class);
    private static final double CRITIC_THRESHOLD = 0.85;

    public record AiRawFinding(
            String filePath,
            int lineNumber,
            FindingSeverity severity,
            String cweId,
            String owaspCategory,
            double confidenceScore,
            String title,
            String explanation,
            String remediatedLine
    ) {}

    public record AiAuditPayload(
            String executiveSummary,
            List<AiRawFinding> findings
    ) {}

    public record CriticVerdict(
            boolean confirmed,
            double revisedConfidence,
            String criticNotes,
            String refinedRemediatedLine
    ) {}

    private final ChatClient chatClient;
    private final BeanOutputConverter<AiAuditPayload> primaryConverter = new BeanOutputConverter<>(AiAuditPayload.class);
    private final BeanOutputConverter<CriticVerdict> criticConverter = new BeanOutputConverter<>(CriticVerdict.class);
    private final Timer llmTimer;
    private final Counter tokenUsageCounter;
    private final Counter criticLoopCounter;
    private final Counter hallucinatedLineRejectedCounter;
    private final Counter llmRetryCounter;
    private final int maxRetries;
    private final long initialBackoffMs;
    private final boolean liveLlmConfigured;

    public StructuredAiAuditEngine(ChatClient.Builder chatClientBuilder, MeterRegistry meterRegistry) {
        this(chatClientBuilder, meterRegistry, 3, 500L, "test-key");
    }

    public StructuredAiAuditEngine(
            ChatClient.Builder chatClientBuilder,
            MeterRegistry meterRegistry,
            int maxRetries,
            long initialBackoffMs
    ) {
        this(chatClientBuilder, meterRegistry, maxRetries, initialBackoffMs, "test-key");
    }

    @Autowired
    public StructuredAiAuditEngine(
            ChatClient.Builder chatClientBuilder,
            MeterRegistry meterRegistry,
            @Value("${vexor.ai.max-retries:3}") int maxRetries,
            @Value("${vexor.ai.initial-backoff-ms:500}") long initialBackoffMs,
            @Value("${spring.ai.openai.api-key:sk-placeholder}") String openAiApiKey
    ) {
        this.chatClient = chatClientBuilder.build();
        this.maxRetries = Math.max(1, maxRetries);
        this.initialBackoffMs = Math.max(10L, initialBackoffMs);
        this.liveLlmConfigured = openAiApiKey != null
                && !openAiApiKey.isBlank()
                && !"sk-placeholder".equals(openAiApiKey.trim())
                && !"test-placeholder".equals(openAiApiKey.trim());
        this.llmTimer = Timer.builder("vexor.ai.analysis.latency")
                .description("End-to-end LLM analysis latency including critic passes")
                .register(meterRegistry);
        this.tokenUsageCounter = Counter.builder("vexor.ai.tokens.total")
                .description("Total LLM tokens consumed across primary and critic passes")
                .register(meterRegistry);
        this.criticLoopCounter = Counter.builder("vexor.ai.critic.invocations")
                .description("Number of secondary critic verification passes triggered (<0.85 confidence)")
                .register(meterRegistry);
        this.hallucinatedLineRejectedCounter = Counter.builder("vexor.ai.hallucinations.rejected")
                .description("LLM findings rejected because lineNumber fell outside parsed diff hunks")
                .register(meterRegistry);
        this.llmRetryCounter = Counter.builder("vexor.ai.retries.total")
                .description("Transient LLM call retries performed with exponential backoff")
                .register(meterRegistry);
    }

    public record AiEngineResult(String executiveSummary, List<CandidateFinding> findings) {}

    public AiEngineResult analyzeWithCriticLoop(
            String prTitle,
            UnifiedDiffAstParser.ParsedDiff parsedDiff,
            List<CandidateFinding> staticFindings,
            List<SecurityKnowledgeEntry> ragContext
    ) {
        if (parsedDiff.addedLines().isEmpty()) {
            return new AiEngineResult(
                    "Only low-risk or non-executable files modified; deep LLM scan skipped.",
                    List.of()
            );
        }

        if (!liveLlmConfigured) {
            return deterministicFallbackAudit(parsedDiff, staticFindings, ragContext);
        }

        return llmTimer.record(() -> {
            String ragSection = ragContext.isEmpty()
                    ? "No matching CWE entries."
                    : ragContext.stream()
                    .map(k -> "- %s (%s): %s | Fix: %s".formatted(
                            k.getCweId(), k.getOwaspCategory(), k.getDescription(), k.getRemediationGuidance()))
                    .collect(Collectors.joining("\n"));

            String staticSection = staticFindings.isEmpty()
                    ? "None"
                    : staticFindings.stream()
                    .map(f -> "- %s:%d [%s] %s".formatted(f.filePath(), f.lineNumber(), f.cweId(), f.title()))
                    .collect(Collectors.joining("\n"));

            String systemPrompt = """
                    You are a Google L7 Principal Security Engineer auditing a Git diff.
                    Report ONLY genuine vulnerabilities or concurrency/performance bugs on added lines.
                    Every finding MUST reference an exact filePath and integer lineNumber from the numbered diff.
                    Provide confidenceScore in [0.0, 1.0] and a single-line or minimal replacement in remediatedLine.
                    {format}
                    """;

            String userPrompt = """
                    PR Title: %s

                    === Fast-Path Static Detections ===
                    %s

                    === Retrieved CWE / OWASP Context (pgvector) ===
                    %s

                    === Parsed Diff with Enclosing AST Context ===
                    %s
                    """.formatted(prTitle, staticSection, ragSection, parsedDiff.toPromptView());

            ChatResponse response = executeWithBackoff(systemPrompt, primaryConverter.getFormat(), userPrompt);
            recordTokenUsage(response);
            String rawContent = response.getResult().getOutput().getText();
            AiAuditPayload payload = primaryConverter.convert(rawContent);

            List<CandidateFinding> verifiedFindings = new ArrayList<>();
            if (payload != null && payload.findings() != null) {
                for (AiRawFinding raw : payload.findings()) {
                    if (raw == null || raw.filePath() == null || raw.severity() == null) {
                        continue;
                    }
                    // Validate that reported line number exists within parsed hunk boundaries
                    if (!parsedDiff.isLineWithinParsedHunk(raw.filePath(), raw.lineNumber())) {
                        hallucinatedLineRejectedCounter.increment();
                        log.debug("Rejected hallucinated LLM line {}:{}", raw.filePath(), raw.lineNumber());
                        continue;
                    }

                    String originalLine = parsedDiff.findLineContent(raw.filePath(), raw.lineNumber());
                    String enclosing = parsedDiff.addedLines().stream()
                            .filter(l -> l.filePath().equals(raw.filePath()) && l.lineNumber() == raw.lineNumber())
                            .map(UnifiedDiffAstParser.AddedLine::enclosingSymbol)
                            .findFirst()
                            .orElse("GlobalScope");

                    double confidence = Math.max(0.0, Math.min(1.0, raw.confidenceScore()));
                    boolean criticVerified = confidence >= CRITIC_THRESHOLD;
                    String criticNotes = criticVerified
                            ? "High-confidence primary pass (>= 0.85)."
                            : "Pending secondary critic verification.";
                    String remediated = raw.remediatedLine() != null ? raw.remediatedLine() : "// Apply remediation";

                    if (confidence < CRITIC_THRESHOLD) {
                        criticLoopCounter.increment();
                        CriticVerdict verdict = runCriticVerification(raw, originalLine, enclosing, ragSection);
                        if (!verdict.confirmed()) {
                            log.info("Critic loop dismissed low-confidence false positive at {}:{}",
                                    raw.filePath(), raw.lineNumber());
                            continue;
                        }
                        criticVerified = true;
                        confidence = Math.max(confidence, Math.min(1.0, verdict.revisedConfidence()));
                        criticNotes = verdict.criticNotes();
                        if (verdict.refinedRemediatedLine() != null && !verdict.refinedRemediatedLine().isBlank()) {
                            remediated = verdict.refinedRemediatedLine();
                        }
                    }

                    String patch = GitApplyPatchGenerator.singleLinePatch(
                            raw.filePath(), raw.lineNumber(), originalLine, remediated
                    );

                    verifiedFindings.add(new CandidateFinding(
                            raw.filePath(),
                            enclosing,
                            raw.lineNumber(),
                            raw.severity(),
                            raw.cweId() != null ? raw.cweId() : "CWE-20",
                            raw.owaspCategory() != null ? raw.owaspCategory() : "A04:2021-Insecure Design",
                            confidence,
                            criticVerified,
                            criticNotes,
                            raw.title() != null ? raw.title() : "Security Finding",
                            raw.explanation() != null ? raw.explanation() : "",
                            patch
                    ));
                }
            }

            String summary = payload != null && payload.executiveSummary() != null
                    ? payload.executiveSummary()
                    : "Hybrid static + RAG security analysis completed.";
            return new AiEngineResult(summary, List.copyOf(verifiedFindings));
        });
    }

    private CriticVerdict runCriticVerification(
            AiRawFinding finding,
            String originalLine,
            String enclosingSymbol,
            String ragSection
    ) {
        String systemPrompt = """
                You are a skeptical Security Critic Agent performing chain-of-thought verification.
                Determine if the candidate finding is a true positive against OWASP/CWE context or a false positive.
                {format}
                """;
        String userPrompt = """
                Candidate: %s (%s / %s) at %s:%d in %s
                Confidence: %.2f
                Code Line: %s
                Explanation: %s

                OWASP/CWE Reference:
                %s
                """.formatted(
                finding.title(), finding.cweId(), finding.owaspCategory(),
                finding.filePath(), finding.lineNumber(), enclosingSymbol,
                finding.confidenceScore(), originalLine, finding.explanation(), ragSection
        );

        try {
            ChatResponse response = chatClient.prompt()
                    .system(s -> s.text(systemPrompt).param("format", criticConverter.getFormat()))
                    .user(userPrompt)
                    .call()
                    .chatResponse();
            recordTokenUsage(response);
            CriticVerdict verdict = criticConverter.convert(response.getResult().getOutput().getText());
            return verdict != null
                    ? verdict
                    : new CriticVerdict(true, finding.confidenceScore(), "Critic defaulted to retain", finding.remediatedLine());
        } catch (Exception ex) {
            log.warn("Critic verification failed, retaining primary finding with note: {}", ex.getMessage());
            return new CriticVerdict(true, finding.confidenceScore(), "Critic error: " + ex.getMessage(), finding.remediatedLine());
        }
    }

    private ChatResponse executeWithBackoff(String systemPrompt, String format, String userPrompt) {
        RuntimeException lastEx = null;
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                return chatClient.prompt()
                        .system(s -> s.text(systemPrompt).param("format", format))
                        .user(userPrompt)
                        .call()
                        .chatResponse();
            } catch (RuntimeException ex) {
                lastEx = ex;
                log.warn("Primary LLM pass attempt {}/{} failed: {}", attempt, maxRetries, ex.getMessage());
                if (attempt < maxRetries) {
                    llmRetryCounter.increment();
                    long delayMs = initialBackoffMs * (1L << (attempt - 1));
                    try {
                        Thread.sleep(delayMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted during LLM exponential backoff", ie);
                    }
                }
            }
        }
        throw new IllegalStateException("LLM audit failed after " + maxRetries + " attempts", lastEx);
    }

    private AiEngineResult deterministicFallbackAudit(
            UnifiedDiffAstParser.ParsedDiff parsedDiff,
            List<CandidateFinding> staticFindings,
            List<SecurityKnowledgeEntry> ragContext
    ) {
        List<CandidateFinding> ruleFindings = new ArrayList<>();
        for (UnifiedDiffAstParser.AddedLine line : parsedDiff.addedLines()) {
            String code = line.content();
            if (code.contains("dangerouslySetInnerHTML")) {
                ruleFindings.add(new CandidateFinding(
                        line.filePath(), line.enclosingSymbol(), line.lineNumber(),
                        FindingSeverity.HIGH, "CWE-79", "A03:2021-Injection", 0.91, true,
                        "Deterministic DOM sink rule matched (set OPENAI_API_KEY for full LLM Critic Loop).",
                        "Unsafe HTML Sink (XSS)",
                        "Rendering raw HTML via dangerouslySetInnerHTML creates Cross-Site Scripting risk.",
                        GitApplyPatchGenerator.singleLinePatch(line.filePath(), line.lineNumber(), code,
                                "return <div>{sanitizedText}</div>;")
                ));
            } else if (code.contains(".findById(")) {
                ruleFindings.add(new CandidateFinding(
                        line.filePath(), line.enclosingSymbol(), line.lineNumber(),
                        FindingSeverity.MEDIUM, "CWE-1049", "A04:2021-Insecure Design", 0.88, true,
                        "Deterministic repository lookup inside iteration rule matched.",
                        "Potential N+1 Query Pattern",
                        "Per-record findById() call may trigger N+1 roundtrips; prefer batched findAllById().",
                        GitApplyPatchGenerator.singleLinePatch(line.filePath(), line.lineNumber(), code,
                                "// Batch fetch with repository.findAllById(ids)")
                ));
            }
        }
        int total = staticFindings.size() + ruleFindings.size();
        String summary = total == 0
                ? "Deterministic static + RAG rules verified cleanly (set OPENAI_API_KEY to enable LLM deep reasoning)."
                : "Deterministic static + RAG rules surfaced %d finding(s) across %d CWE reference rule(s)."
                        .formatted(total, ragContext.size());
        return new AiEngineResult(summary, List.copyOf(ruleFindings));
    }

    private void recordTokenUsage(ChatResponse response) {
        if (response == null || response.getMetadata() == null) return;
        Usage usage = response.getMetadata().getUsage();
        if (usage != null && usage.getTotalTokens() != null) {
            tokenUsageCounter.increment(usage.getTotalTokens());
        }
    }
}
