# Vexor AI — Autonomous PR Security, Performance & Architecture Reviewer

[![Vexor AI CI](https://github.com/shashankshashank4023-cmyk/vexor-ai/actions/workflows/ci.yml/badge.svg)](https://github.com/shashankshashank4023-cmyk/vexor-ai/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21%20Virtual%20Threads-000000?style=flat&logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.4.3-000000?style=flat&logo=springboot)
![PostgreSQL pgvector](https://img.shields.io/badge/PostgreSQL-pgvector-000000?style=flat&logo=postgresql)
![React TypeScript](https://img.shields.io/badge/React%2018-TypeScript-000000?style=flat&logo=react)
![License: MIT](https://img.shields.io/badge/License-MIT-000000?style=flat)

**Vexor AI** is an event-driven, fault-tolerant pull request security and architecture review platform. It pairs a **zero-latency deterministic static analysis tier** with **PostgreSQL `pgvector` RAG**, a **self-correcting Spring AI Critic Loop**, **Transactional Outbox scheduling on Java 21 Virtual Threads**, and a **monochrome developer workbench** with real-time Server-Sent Events (SSE) and an interactive `git apply` Fix Simulator.

### Live Deployments
- **Interactive Workbench (Vercel):** https://vexor-ui.vercel.app/
- **Full-Stack API & UI (Railway):** https://vexor-ai-production.up.railway.app/
- **Health Check:** https://vexor-ai-production.up.railway.app/actuator/health

[![Vexor AI dark-mode workspace sign-in screen showing Hybrid Static + Critic Loop Engine, Transactional Outbox, Segregation of Duties, and evaluation accounts](./assets/vexor-signin.jpg)](https://vexor-ui.vercel.app/)


---

## System Architecture

```mermaid
flowchart LR
    GH["GitHub Webhook / Sandbox"] -->|"HMAC-SHA256 + X-GitHub-Delivery"| ING["Ingestion Gateway"]
    ING -->|"Redis Lua / Bucket4j"| RL["Per-Repo Rate Limiter"]
    ING -->|"ACID Tx + Force-Push Fence"| DB[("PostgreSQL 16 + pgvector")]
    DB -->|"Transactional Outbox"| RELAY["Outbox Relay (Java 21 Virtual Threads)"]
    RELAY --> PARSE["AST Diff Parser (<5ms)"]
    PARSE -->|"Regex + Shannon Entropy"| STAT["Static Secret Scanner"]
    STAT --> RAG["pgvector HNSW CWE/OWASP RAG"]
    RAG --> LLM["Spring AI + Critic Loop (<0.85)"]
    LLM -->|"git apply Patches"| FSM["@Version FSM + Immutable Ledger"]
    FSM -->|"text/event-stream"| UI["React Split-Screen Workbench & Fix Simulator"]
```

---

## Core Engineering Highlights

| Layer | Implementation |
| --- | --- |
| **Non-Blocking Ingestion** | Constant-time `MessageDigest.isEqual` HMAC-SHA256 verification against AES-256-GCM encrypted repository secrets, `X-GitHub-Delivery` unique deduplication, and atomic `transactional_outbox` persistence. |
| **Force-Push Fencing** | Out-of-order GitHub `synchronize` events track `head_sha`, mark stale reviews `superseded`, cancel pending outbox tasks, and abort in-flight workers before outdated findings commit. |
| **Distributed Rate Limiting** | Per-repository atomic Redis Lua Token Bucket script with automatic in-memory Bucket4j fallback. |
| **Hybrid Static + Critic Loop** | Filters lockfiles/docs, maps added lines to enclosing `Class#method` AST context, runs Shannon-entropy ($H \ge 3.85$) + regex scans, queries `pgvector` (`vector_cosine_ops` HNSW), validates line numbers inside hunk bounds, and runs a secondary Critic verification pass for confidence `< 0.85`. |
| **Governance & RBAC** | Stateless JWT authentication (`ADMIN`, `SECURITY_REVIEWER`, `DEVELOPER`), JPA `@Version` FSM, PostgreSQL `BEFORE UPDATE OR DELETE` trigger on `pipeline_telemetry_events`, and **Segregation of Duties** preventing PR authors from overriding their own reviews. |
| **Interactive Workbench** | Monochrome Black & White React 18 + TypeScript UI featuring live SSE stage latency telemetry, `react-diff-viewer-continued` split diff rendering, and a **Preview & Apply Patch** Fix Simulator that recalculates PR Risk & Security Scores in real time. |

---

## Multi-Module Repository Layout

```text
vexor-platform/
├── vexor-domain/       # Entities (@Version), PgVectorType, Repositories, ReviewStateMachine
├── vexor-analysis/     # UnifiedDiffAstParser, ShannonEntropySecretScanner, RagKnowledgeService, Critic Loop
├── vexor-api/          # Webhooks, OutboxRelayScheduler, Bucket4j/Redis, SSE, JWT RBAC, Flyway
├── vexor-ui/           # React 18 + TypeScript + Tailwind + react-diff-viewer-continued
├── Dockerfile          # 3-stage build bundling vexor-ui inside vexor-api
├── docker-compose.yml  # PostgreSQL 16 (pgvector) + Redis 7 + Backend
├── railway.toml        # Railway deployment manifest
└── render.yaml         # Render Blueprint manifest
```

---

## Quick Start

### 1. Run with Docker Compose
```bash
git clone https://github.com/shashankshashank4023-cmyk/vexor-ai.git
cd vexor-ai
docker compose up --build
```
Open `http://localhost:8080`.

### 2. Run Locally (Backend + Frontend)
```bash
# Start PostgreSQL (pgvector) & Redis
docker compose up -d postgres redis

# Run Spring Boot API (Java 21 + Maven)
mvn -pl vexor-api spring-boot:run

# Run React Workbench
cd vexor-ui
npm install
npm run dev
```

### 3. Run Automated Tests
```bash
# Backend unit + Testcontainers (pgvector) + WireMock integration tests
mvn test

# Frontend strict TypeScript & Vite production build
cd vexor-ui && npm run build
```

---

## Evaluation Personas (Demo Seed Enabled)

| Role | Email | Password | Capabilities |
| --- | --- | --- | --- |
| `DEVELOPER` | `dev@vexor.dev` | `VexorDev123!` | Inspect PRs, run Live SSE Sandbox, simulate patches |
| `SECURITY_REVIEWER` | `reviewer@vexor.dev` | `VexorRev123!` | Override non-self-authored PRs with audit justification |
| `ADMIN` | `admin@vexor.dev` | `VexorAdmin123!` | Register monitored repositories & seed CWE/OWASP vectors |

---

## Contributing
Pull requests and issues are welcome! Fork the repository, create a feature branch, ensure `mvn test` and `npm run build` pass, and open a PR.

Licensed under the [MIT License](LICENSE).
