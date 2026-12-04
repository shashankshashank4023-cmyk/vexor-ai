package com.vexor.analysis.rag;

import com.vexor.domain.entity.SecurityKnowledgeEntry;
import com.vexor.domain.persistence.PgVectorType;
import com.vexor.domain.repository.SecurityKnowledgeBaseRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Manages the CWE Top 25 + OWASP Top 10 vector knowledge base in PostgreSQL {@code pgvector}
 * and records retrieval precision/latency metrics via Micrometer.
 */
@Service
public class RagKnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(RagKnowledgeService.class);
    private static final int MAX_EMBEDDING_CHARS = 8000;

    private final SecurityKnowledgeBaseRepository knowledgeRepository;
    private final EmbeddingModel embeddingModel;
    private final Timer retrievalTimer;
    private final Counter retrievalHitCounter;
    private final Counter retrievalMissCounter;

    public RagKnowledgeService(
            SecurityKnowledgeBaseRepository knowledgeRepository,
            EmbeddingModel embeddingModel,
            MeterRegistry meterRegistry
    ) {
        this.knowledgeRepository = knowledgeRepository;
        this.embeddingModel = embeddingModel;
        this.retrievalTimer = Timer.builder("vexor.rag.retrieval.latency")
                .description("Latency of pgvector HNSW cosine retrieval")
                .register(meterRegistry);
        this.retrievalHitCounter = Counter.builder("vexor.rag.retrieval.hits")
                .description("Number of non-empty RAG context retrievals")
                .register(meterRegistry);
        this.retrievalMissCounter = Counter.builder("vexor.rag.retrieval.misses")
                .description("Number of empty or skipped RAG context retrievals")
                .register(meterRegistry);
    }

    @Transactional
    public void seedDefaultKnowledgeBaseIfEmpty() {
        if (knowledgeRepository.count() > 0) {
            return;
        }
        List<SecurityKnowledgeEntry> baseline = defaultCweOwaspCatalog().stream()
                .map(spec -> {
                    float[] embedding = tryEmbed(spec.cweId() + " " + spec.owasp() + " " + spec.title() + " " + spec.description());
                    return new SecurityKnowledgeEntry(
                            spec.cweId(),
                            spec.owasp(),
                            spec.title(),
                            spec.description(),
                            spec.remediation(),
                            embedding
                    );
                })
                .toList();
        knowledgeRepository.saveAll(baseline);
        log.info("Seeded {} CWE/OWASP entries into security_knowledge_base", baseline.size());
    }

    @Transactional
    public SecurityKnowledgeEntry upsertKnowledgeEntry(
            String cweId,
            String owaspCategory,
            String title,
            String description,
            String remediationGuidance
    ) {
        float[] embedding = tryEmbed(cweId + " " + owaspCategory + " " + title + " " + description);
        SecurityKnowledgeEntry entry = knowledgeRepository.findByCweId(cweId)
                .map(existing -> {
                    existing.setOwaspCategory(owaspCategory);
                    existing.setTitle(title);
                    existing.setDescription(description);
                    existing.setRemediationGuidance(remediationGuidance);
                    existing.setEmbedding(embedding);
                    return existing;
                })
                .orElseGet(() -> new SecurityKnowledgeEntry(
                        cweId, owaspCategory, title, description, remediationGuidance, embedding
                ));
        return knowledgeRepository.save(entry);
    }

    @Transactional(readOnly = true)
    public List<SecurityKnowledgeEntry> retrieveTopContext(String diffCorpus, int topK) {
        if (diffCorpus == null || diffCorpus.isBlank()) {
            retrievalMissCounter.increment();
            return List.of();
        }
        return retrievalTimer.record(() -> {
            try {
                float[] queryVec = embeddingModel.embed(truncate(diffCorpus));
                List<SecurityKnowledgeEntry> results = knowledgeRepository
                        .findTopRelevant(PgVectorType.formatVector(queryVec), topK);
                if (results.isEmpty()) {
                    retrievalMissCounter.increment();
                } else {
                    retrievalHitCounter.increment();
                }
                return results;
            } catch (Exception ex) {
                log.warn("RAG vector query fallback (embedding unavailable): {}", ex.getMessage());
                retrievalMissCounter.increment();
                return knowledgeRepository.findAll().stream().limit(topK).toList();
            }
        });
    }

    private float[] tryEmbed(String text) {
        try {
            return embeddingModel.embed(truncate(text));
        } catch (Exception ex) {
            return null;
        }
    }

    private static String truncate(String text) {
        return text.length() <= MAX_EMBEDDING_CHARS ? text : text.substring(0, MAX_EMBEDDING_CHARS);
    }

    private record CatalogSpec(String cweId, String owasp, String title, String description, String remediation) {}

    private static List<CatalogSpec> defaultCweOwaspCatalog() {
        return List.of(
                new CatalogSpec("CWE-89", "A03:2021-Injection", "SQL Injection",
                        "Improper neutralization of special elements in SQL commands via string concatenation.",
                        "Use parameterized queries, PreparedStatement, or JPA named bind parameters."),
                new CatalogSpec("CWE-79", "A03:2021-Injection", "Cross-Site Scripting (XSS)",
                        "Unsanitized user input rendered in HTML/DOM sinks such as dangerouslySetInnerHTML.",
                        "Contextually escape output or sanitize with strict DOMPurify allowlists."),
                new CatalogSpec("CWE-78", "A03:2021-Injection", "OS Command Injection",
                        "Constructing OS shell commands from untrusted input passed to ProcessBuilder or Runtime.exec.",
                        "Avoid shell invocation; pass fixed executable + argument arrays."),
                new CatalogSpec("CWE-798", "A07:2021-Identification and Authentication Failures", "Hardcoded Credentials",
                        "Embedding API keys, JWT signing secrets, or passwords directly in source files.",
                        "Inject secrets from Vault, KMS, or runtime environment variables."),
                new CatalogSpec("CWE-321", "A02:2021-Cryptographic Failures", "Hardcoded Cryptographic Key",
                        "Private RSA/EC keys or symmetric AES keys committed into repository.",
                        "Store private key material in HSM/KMS and rotate compromised keys."),
                new CatalogSpec("CWE-362", "A04:2021-Insecure Design", "Race Condition (TOCTOU)",
                        "Non-atomic check-then-act state mutation across concurrent threads or requests.",
                        "Use database @Version optimistic locking, atomic Lua scripts, or CAS updates."),
                new CatalogSpec("CWE-918", "A10:2021-Server-Side Request Forgery", "Server-Side Request Forgery (SSRF)",
                        "Server fetches user-controlled URLs without host allowlisting or metadata IP blocking.",
                        "Enforce strict allowlists and block link-local/private CIDR ranges."),
                new CatalogSpec("CWE-22", "A01:2021-Broken Access Control", "Path Traversal",
                        "Constructing filesystem paths with user input containing '../' sequences.",
                        "Normalize paths and verify canonical path starts within base directory."),
                new CatalogSpec("CWE-502", "A08:2021-Software and Data Integrity Failures", "Insecure Deserialization",
                        "Deserializing untrusted byte streams with ObjectInputStream or polymorphic JSON.",
                        "Use strict DTO schemas and avoid Java native serialization."),
                new CatalogSpec("CWE-862", "A01:2021-Broken Access Control", "Missing Authorization",
                        "Endpoint or service method mutates sensitive resources without RBAC/ownership checks.",
                        "Enforce @PreAuthorize and server-side ownership/segregation-of-duties checks."),
                new CatalogSpec("CWE-287", "A07:2021-Identification and Authentication Failures", "Improper Authentication",
                        "Weak signature comparison or skipping token/HMAC verification.",
                        "Verify JWT/HMAC signatures using constant-time MessageDigest.isEqual."),
                new CatalogSpec("CWE-611", "A05:2021-Security Misconfiguration", "XML External Entity (XXE)",
                        "XML parsers enabled with external entity resolution.",
                        "Disable DOCTYPE and external entity features on DocumentBuilderFactory."),
                new CatalogSpec("CWE-1049", "A04:2021-Insecure Design", "N+1 Query Performance Anti-Pattern",
                        "Database queries executed sequentially inside collection iteration loops.",
                        "Batch fetches using @EntityGraph, JOIN FETCH, or findAllById()."),
                new CatalogSpec("CWE-327", "A02:2021-Cryptographic Failures", "Broken Cryptographic Algorithm",
                        "Use of MD5, SHA-1, ECB mode, or non-CSPRNG java.util.Random for security tokens.",
                        "Use AES-256-GCM, SHA-256/SHA-512, and java.security.SecureRandom.")
        );
    }
}
