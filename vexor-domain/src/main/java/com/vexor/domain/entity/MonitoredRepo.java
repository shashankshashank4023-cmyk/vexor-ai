package com.vexor.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "repositories")
public class MonitoredRepo {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    private UserAccount owner;

    @Column(name = "repo_full_name", nullable = false, unique = true, length = 255)
    private String repoFullName;

    @Column(name = "encrypted_webhook_secret", nullable = false, length = 512)
    private String encryptedWebhookSecret;

    @Column(name = "rate_limit_rpm", nullable = false)
    private int rateLimitRpm = 12;

    @Column(name = "min_passing_score", nullable = false)
    private int minPassingScore = 80;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected MonitoredRepo() {}

    public MonitoredRepo(
            UserAccount owner,
            String repoFullName,
            String encryptedWebhookSecret,
            int rateLimitRpm,
            int minPassingScore
    ) {
        this.owner = owner;
        this.repoFullName = repoFullName;
        this.encryptedWebhookSecret = encryptedWebhookSecret;
        this.rateLimitRpm = rateLimitRpm;
        this.minPassingScore = minPassingScore;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UserAccount getOwner() { return owner; }
    public String getRepoFullName() { return repoFullName; }
    public String getEncryptedWebhookSecret() { return encryptedWebhookSecret; }
    public int getRateLimitRpm() { return rateLimitRpm; }
    public int getMinPassingScore() { return minPassingScore; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
