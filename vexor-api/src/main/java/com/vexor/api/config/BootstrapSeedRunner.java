package com.vexor.api.config;

import com.vexor.analysis.rag.RagKnowledgeService;
import com.vexor.api.security.WebhookSecretCipher;
import com.vexor.domain.entity.MonitoredRepo;
import com.vexor.domain.entity.PipelineTelemetryEvent;
import com.vexor.domain.entity.PrReview;
import com.vexor.domain.entity.UserAccount;
import com.vexor.domain.entity.VulnerabilityFinding;
import com.vexor.domain.model.FindingSeverity;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.model.UserRole;
import com.vexor.domain.repository.MonitoredRepoRepository;
import com.vexor.domain.repository.PipelineTelemetryRepository;
import com.vexor.domain.repository.PrReviewRepository;
import com.vexor.domain.repository.UserAccountRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
@ConditionalOnProperty(name = "vexor.seed-demo-data", havingValue = "true", matchIfMissing = true)
public class BootstrapSeedRunner implements ApplicationRunner {

    private final UserAccountRepository userRepo;
    private final MonitoredRepoRepository repoRepository;
    private final PrReviewRepository prReviewRepository;
    private final PipelineTelemetryRepository telemetryRepository;
    private final RagKnowledgeService ragKnowledgeService;
    private final PasswordEncoder passwordEncoder;
    private final WebhookSecretCipher secretCipher;

    public BootstrapSeedRunner(
            UserAccountRepository userRepo,
            MonitoredRepoRepository repoRepository,
            PrReviewRepository prReviewRepository,
            PipelineTelemetryRepository telemetryRepository,
            RagKnowledgeService ragKnowledgeService,
            PasswordEncoder passwordEncoder,
            WebhookSecretCipher secretCipher
    ) {
        this.userRepo = userRepo;
        this.repoRepository = repoRepository;
        this.prReviewRepository = prReviewRepository;
        this.telemetryRepository = telemetryRepository;
        this.ragKnowledgeService = ragKnowledgeService;
        this.passwordEncoder = passwordEncoder;
        this.secretCipher = secretCipher;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        MonitoredRepo demoRepo = null;
        if (userRepo.count() == 0) {
            userRepo.save(new UserAccount("dev@vexor.dev", passwordEncoder.encode("VexorDev123!"), "alex-dev", UserRole.DEVELOPER));
            userRepo.save(new UserAccount("reviewer@vexor.dev", passwordEncoder.encode("VexorRev123!"), "maya-sec", UserRole.SECURITY_REVIEWER));
            UserAccount admin = userRepo.save(new UserAccount("admin@vexor.dev", passwordEncoder.encode("VexorAdmin123!"), "vexor-admin", UserRole.ADMIN));
            demoRepo = repoRepository.save(new MonitoredRepo(admin, "vexor-org/payment-gateway", secretCipher.encrypt("vexor-l7-secret"), 20, 80));
        } else {
            demoRepo = repoRepository.findByRepoFullNameAndActiveTrue("vexor-org/payment-gateway").orElse(null);
        }

        ragKnowledgeService.seedDefaultKnowledgeBaseIfEmpty();

        if (prReviewRepository.count() == 0 && demoRepo != null) {
            String sampleDiff = """
                    diff --git a/src/main/java/com/vexor/payments/MerchantDao.java b/src/main/java/com/vexor/payments/MerchantDao.java
                    --- a/src/main/java/com/vexor/payments/MerchantDao.java
                    +++ b/src/main/java/com/vexor/payments/MerchantDao.java
                    @@ -18,5 +18,9 @@ public class MerchantDao {
                         public Merchant findByEmail(String email) {
                    -        return merchantRepository.findByEmail(email);
                    +        String awsKey = "AKIAIOSFODNN7EXAMPLE";
                    +        String sql = "SELECT * FROM merchants WHERE email = '" + email + "'";
                    +        return jdbcTemplate.queryForObject(sql, Merchant.class);
                         }
                    +
                    +    public void syncAll(List<UUID> ids) {
                    +        for (UUID id : ids) {
                    +            merchantRepository.findById(id).ifPresent(this::pushToLedger);
                    +        }
                    +    }""";

            PrReview sample = new PrReview(
                    demoRepo,
                    "gh-delivery-seed-201",
                    201,
                    "feat(payments): dynamic merchant query + S3 webhook signing",
                    "alex-dev",
                    "c4e91a7b2d8f0123456789abcdef0123456789ab",
                    sampleDiff
            );
            sample.setStatus(ReviewStage.VERIFIED);
            sample.setRiskScore(88);
            sample.setSecurityScore(12);
            sample.setExecutiveSummary(
                    "Fast-path scanner flagged a hardcoded AWS Access Key (CWE-798), SQL Injection (CWE-89), and N+1 query pattern (CWE-1049). Valid git-apply patches generated."
            );

            sample.addFinding(new VulnerabilityFinding(
                    "src/main/java/com/vexor/payments/MerchantDao.java",
                    "MerchantDao#findByEmail",
                    19,
                    FindingSeverity.CRITICAL,
                    "CWE-798",
                    "A07:2021-Identification and Authentication Failures",
                    0.99,
                    true,
                    "Deterministic fast-path regex signature: AWS_ACCESS_KEY",
                    "Hardcoded AWS Access Key ID",
                    "Static AWS IAM access key literal embedded directly inside MerchantDao#findByEmail.",
                    "--- a/src/main/java/com/vexor/payments/MerchantDao.java\n+++ b/src/main/java/com/vexor/payments/MerchantDao.java\n@@ -19,1 +19,1 @@\n-        String awsKey = \"AKIAIOSFODNN7EXAMPLE\";\n+        String awsKey = System.getenv(\"AWS_ACCESS_KEY_ID\");",
                    45
            ));
            sample.addFinding(new VulnerabilityFinding(
                    "src/main/java/com/vexor/payments/MerchantDao.java",
                    "MerchantDao#findByEmail",
                    20,
                    FindingSeverity.HIGH,
                    "CWE-89",
                    "A03:2021-Injection",
                    0.94,
                    true,
                    "Confirmed untrusted email parameter concatenated into SQL sink.",
                    "SQL Injection via String Concatenation",
                    "Unsanitized string concatenation in SQL query allows arbitrary SQL command execution.",
                    "--- a/src/main/java/com/vexor/payments/MerchantDao.java\n+++ b/src/main/java/com/vexor/payments/MerchantDao.java\n@@ -20,1 +20,1 @@\n-        String sql = \"SELECT * FROM merchants WHERE email = '\" + email + \"'\";\n+        String sql = \"SELECT * FROM merchants WHERE email = ?\";",
                    28
            ));
            sample.addFinding(new VulnerabilityFinding(
                    "src/main/java/com/vexor/payments/MerchantDao.java",
                    "MerchantDao#syncAll",
                    25,
                    FindingSeverity.MEDIUM,
                    "CWE-1049",
                    "A04:2021-Insecure Design",
                    0.89,
                    true,
                    "Critic verification confirmed sequential DB roundtrips inside loop.",
                    "N+1 Database Query Inside Loop",
                    "Calling findById() per element triggers O(N) SQL roundtrips under load.",
                    "--- a/src/main/java/com/vexor/payments/MerchantDao.java\n+++ b/src/main/java/com/vexor/payments/MerchantDao.java\n@@ -25,1 +25,1 @@\n-            merchantRepository.findById(id).ifPresent(this::pushToLedger);\n+            // Batch via merchantRepository.findAllById(ids).forEach(this::pushToLedger);",
                    15
            ));

            PrReview saved = prReviewRepository.saveAndFlush(sample);
            telemetryRepository.saveAll(List.of(
                    new PipelineTelemetryEvent(saved, null, null, ReviewStage.QUEUED, 0L,
                            "Webhook ingested (<12ms) via Transactional Outbox"),
                    new PipelineTelemetryEvent(saved, null, ReviewStage.QUEUED, ReviewStage.PARSING, 3L,
                            "Mapped 2 AST scopes (MerchantDao#findByEmail, MerchantDao#syncAll)"),
                    new PipelineTelemetryEvent(saved, null, ReviewStage.PARSING, ReviewStage.SCANNING_STATIC, 2L,
                            "Fast-path Shannon entropy + regex scanner flagged 2 hits"),
                    new PipelineTelemetryEvent(saved, null, ReviewStage.SCANNING_STATIC, ReviewStage.ANALYZING_AI, 410L,
                            "pgvector CWE Top 25 RAG + Critic verification completed"),
                    new PipelineTelemetryEvent(saved, null, ReviewStage.ANALYZING_AI, ReviewStage.PATCH_PROPOSED, 15L,
                            "Proposed 3 git-apply remediation patches (risk=88, securityScore=12)"),
                    new PipelineTelemetryEvent(saved, null, ReviewStage.PATCH_PROPOSED, ReviewStage.VERIFIED, 3L,
                            "Pipeline verification finalized")
            ));
        }
    }
}
