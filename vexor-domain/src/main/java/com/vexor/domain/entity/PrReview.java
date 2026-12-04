package com.vexor.domain.entity;

import com.vexor.domain.model.ReviewStage;
import jakarta.persistence.CascadeType;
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
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "pr_reviews")
public class PrReview {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "repo_id")
    private MonitoredRepo repository;

    @Column(name = "delivery_id", nullable = false, unique = true, length = 128)
    private String deliveryId;

    @Column(name = "pr_number", nullable = false)
    private int prNumber;

    @Column(name = "pr_title", nullable = false, length = 500)
    private String prTitle;

    @Column(name = "author_handle", nullable = false, length = 100)
    private String authorHandle;

    @Column(name = "head_sha", nullable = false, length = 64)
    private String headSha;

    @Column(name = "superseded", nullable = false)
    private boolean superseded = false;

    @Column(name = "superseded_by_sha", length = 64)
    private String supersededBySha;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private ReviewStage status;

    @Column(name = "security_score")
    private Integer securityScore;

    @Column(name = "risk_score")
    private Integer riskScore;

    @Column(name = "executive_summary", columnDefinition = "TEXT")
    private String executiveSummary;

    @Column(name = "raw_diff", nullable = false, columnDefinition = "TEXT")
    private String rawDiff;

    @OneToMany(mappedBy = "prReview", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<VulnerabilityFinding> findings = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PrReview() {}

    public PrReview(
            MonitoredRepo repository,
            String deliveryId,
            int prNumber,
            String prTitle,
            String authorHandle,
            String headSha,
            String rawDiff
    ) {
        this.repository = repository;
        this.deliveryId = deliveryId;
        this.prNumber = prNumber;
        this.prTitle = prTitle;
        this.authorHandle = authorHandle;
        this.headSha = headSha;
        this.rawDiff = rawDiff;
        this.status = ReviewStage.QUEUED;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public void addFinding(VulnerabilityFinding finding) {
        finding.assignReview(this);
        findings.add(finding);
    }

    public void clearFindings() {
        findings.clear();
    }

    public void markSupersededBy(String newerSha) {
        this.superseded = true;
        this.supersededBySha = newerSha;
    }

    public UUID getId() { return id; }
    public Long getVersion() { return version; }
    public MonitoredRepo getRepository() { return repository; }
    public String getDeliveryId() { return deliveryId; }
    public int getPrNumber() { return prNumber; }
    public String getPrTitle() { return prTitle; }
    public String getAuthorHandle() { return authorHandle; }
    public String getHeadSha() { return headSha; }
    public boolean isSuperseded() { return superseded; }
    public String getSupersededBySha() { return supersededBySha; }
    public ReviewStage getStatus() { return status; }
    public void setStatus(ReviewStage status) { this.status = status; }
    public Integer getSecurityScore() { return securityScore; }
    public void setSecurityScore(Integer securityScore) { this.securityScore = securityScore; }
    public Integer getRiskScore() { return riskScore; }
    public void setRiskScore(Integer riskScore) { this.riskScore = riskScore; }
    public String getExecutiveSummary() { return executiveSummary; }
    public void setExecutiveSummary(String executiveSummary) { this.executiveSummary = executiveSummary; }
    public String getRawDiff() { return rawDiff; }
    public List<VulnerabilityFinding> getFindings() { return Collections.unmodifiableList(findings); }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
