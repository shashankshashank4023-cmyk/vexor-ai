-- =============================================================================
-- Vexor L7 Platform Schema (PostgreSQL 16+ / pgvector + Transactional Outbox)
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS vector;

-- 1. Users & RBAC (ADMIN, SECURITY_REVIEWER, DEVELOPER)
CREATE TABLE users (
    id              UUID PRIMARY KEY,
    email           VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    github_username VARCHAR(100) NOT NULL UNIQUE,
    role            VARCHAR(32)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_users_role CHECK (role IN ('ADMIN', 'SECURITY_REVIEWER', 'DEVELOPER'))
);

-- 2. Monitored Repositories with Bucket4j Per-Repo Rate Limit Config
CREATE TABLE repositories (
    id                       UUID PRIMARY KEY,
    owner_id                 UUID         NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    repo_full_name           VARCHAR(255) NOT NULL UNIQUE,
    encrypted_webhook_secret VARCHAR(512) NOT NULL,
    rate_limit_rpm           INT          NOT NULL DEFAULT 12,
    min_passing_score        INT          NOT NULL DEFAULT 80,
    is_active                BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_repositories_rpm CHECK (rate_limit_rpm > 0),
    CONSTRAINT chk_repositories_min_score CHECK (min_passing_score BETWEEN 0 AND 100)
);

CREATE INDEX idx_repositories_active_name ON repositories (repo_full_name) WHERE is_active = TRUE;

-- 3. CWE Top 25 & OWASP Top 10 Vector Knowledge Base (pgvector)
CREATE TABLE security_knowledge_base (
    id                   UUID PRIMARY KEY,
    cwe_id               VARCHAR(32)  NOT NULL UNIQUE,
    owasp_category       VARCHAR(100) NOT NULL,
    title                VARCHAR(255) NOT NULL,
    description          TEXT         NOT NULL,
    remediation_guidance TEXT         NOT NULL,
    embedding            vector(1536)
);

CREATE INDEX idx_skb_embedding_hnsw
    ON security_knowledge_base USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);

-- 4. Pull Request Reviews (Optimistic Locking + X-GitHub-Delivery Idempotency + Force-Push Fencing)
CREATE TABLE pr_reviews (
    id                UUID PRIMARY KEY,
    version           BIGINT       NOT NULL DEFAULT 0,
    repo_id           UUID         REFERENCES repositories (id) ON DELETE SET NULL,
    delivery_id       VARCHAR(128) NOT NULL UNIQUE,
    pr_number         INT          NOT NULL,
    pr_title          VARCHAR(500) NOT NULL,
    author_handle     VARCHAR(100) NOT NULL,
    head_sha          VARCHAR(64)  NOT NULL,
    superseded        BOOLEAN      NOT NULL DEFAULT FALSE,
    superseded_by_sha VARCHAR(64),
    status            VARCHAR(32)  NOT NULL,
    security_score    INT,
    risk_score        INT,
    executive_summary TEXT,
    raw_diff          TEXT         NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_pr_reviews_status CHECK (
        status IN ('QUEUED', 'PARSING', 'SCANNING_STATIC', 'ANALYZING_AI', 'PATCH_PROPOSED', 'VERIFIED', 'OVERRIDDEN', 'FAILED')
    ),
    CONSTRAINT chk_pr_reviews_sec_score CHECK (security_score IS NULL OR (security_score BETWEEN 0 AND 100)),
    CONSTRAINT chk_pr_reviews_risk_score CHECK (risk_score IS NULL OR (risk_score BETWEEN 0 AND 100))
);

CREATE INDEX idx_pr_reviews_delivery ON pr_reviews (delivery_id);
CREATE INDEX idx_pr_reviews_repo_pr_sha ON pr_reviews (repo_id, pr_number, head_sha);
CREATE INDEX idx_pr_reviews_status_created ON pr_reviews (status, created_at DESC);

-- 5. Confirmed Vulnerability Findings + Git Apply Remediation Patches
CREATE TABLE vulnerability_findings (
    id               UUID PRIMARY KEY,
    pr_review_id     UUID             NOT NULL REFERENCES pr_reviews (id) ON DELETE CASCADE,
    file_path        VARCHAR(1024)    NOT NULL,
    enclosing_symbol VARCHAR(255),
    line_number      INT              NOT NULL,
    severity         VARCHAR(16)      NOT NULL,
    cwe_id           VARCHAR(32)      NOT NULL,
    owasp_category   VARCHAR(100)     NOT NULL,
    confidence_score DOUBLE PRECISION NOT NULL,
    critic_verified  BOOLEAN          NOT NULL DEFAULT FALSE,
    critic_notes     TEXT,
    title            VARCHAR(255)     NOT NULL,
    explanation      TEXT             NOT NULL,
    unified_patch    TEXT             NOT NULL,
    risk_weight      INT              NOT NULL DEFAULT 15,
    is_applied       BOOLEAN          NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMPTZ      NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_vf_severity CHECK (severity IN ('INFO', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_vf_confidence CHECK (confidence_score >= 0.0 AND confidence_score <= 1.0)
);

CREATE INDEX idx_vf_pr_review_id ON vulnerability_findings (pr_review_id);

-- 6. Transactional Outbox Table (Atomic Persistence + Async Dispatch)
CREATE TABLE transactional_outbox (
    id              UUID PRIMARY KEY,
    aggregate_type  VARCHAR(64)  NOT NULL,
    aggregate_id    UUID         NOT NULL,
    event_type      VARCHAR(64)  NOT NULL,
    head_sha        VARCHAR(64)  NOT NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(24)  NOT NULL DEFAULT 'PENDING',
    attempts        INT          NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    processed_at    TIMESTAMPTZ,
    CONSTRAINT chk_outbox_status CHECK (status IN ('PENDING', 'DISPATCHED', 'CANCELLED', 'FAILED'))
);

CREATE INDEX idx_outbox_pending ON transactional_outbox (status, next_attempt_at ASC)
    WHERE status = 'PENDING';
CREATE INDEX idx_outbox_aggregate ON transactional_outbox (aggregate_id, head_sha);

-- 7. Append-Only Pipeline Telemetry & State Audit Ledger
CREATE TABLE pipeline_telemetry_events (
    id             UUID PRIMARY KEY,
    pr_review_id   UUID        NOT NULL REFERENCES pr_reviews (id) ON DELETE RESTRICT,
    actor_id       UUID        REFERENCES users (id) ON DELETE RESTRICT,
    previous_stage VARCHAR(32),
    new_stage      VARCHAR(32) NOT NULL,
    latency_ms     BIGINT      NOT NULL DEFAULT 0,
    message        TEXT        NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_pte_new_stage CHECK (
        new_stage IN ('QUEUED', 'PARSING', 'SCANNING_STATIC', 'ANALYZING_AI', 'PATCH_PROPOSED', 'VERIFIED', 'OVERRIDDEN', 'FAILED')
    )
);

CREATE INDEX idx_pte_review_created ON pipeline_telemetry_events (pr_review_id, created_at ASC);

CREATE OR REPLACE FUNCTION forbid_telemetry_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'pipeline_telemetry_events is immutable; % operations are forbidden', TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_pipeline_telemetry_immutable
    BEFORE UPDATE OR DELETE ON pipeline_telemetry_events
    FOR EACH ROW
    EXECUTE FUNCTION forbid_telemetry_ledger_mutation();
