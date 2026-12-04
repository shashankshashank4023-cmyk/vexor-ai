# Vexor AI — Autonomous PR Security & Code Review Platform

Multi-module distributed architecture built with **Java 21 (Virtual Threads)**, **Spring Boot 3.4**, **Spring AI**, **PostgreSQL 16 (`pgvector`)**, **Bucket4j**, **Micrometer/OpenTelemetry**, and **React 18 + TypeScript**.

## Multi-Module Structure
- `vexor-domain`: Domain enums (`ReviewStage`, `UserRole`, `FindingSeverity`), `@Version` JPA entities (`PrReview`, `VulnerabilityFinding`, `TransactionalOutboxEvent`, `PipelineTelemetryEvent`, `SecurityKnowledgeEntry`), `PgVectorType`, repositories, and `ReviewStateMachine`.
- `vexor-analysis`: `UnifiedDiffAstParser` (AST symbol mapping + low-risk file filtering + hunk line-boundary validation), `ShannonEntropySecretScanner`, `GitApplyPatchGenerator`, `RagKnowledgeService` (CWE/OWASP `pgvector` RAG + Micrometer metrics), `StructuredAiAuditEngine` (`BeanOutputConverter` + `< 0.85` confidence Critic Loop), `ForcePushFenceCoordinator`, and `HybridPrAnalysisPipeline`.
- `vexor-api`: Non-blocking `POST /api/v1/webhooks/github` (`X-GitHub-Delivery` deduplication, `MessageDigest.isEqual` HMAC-SHA256, Bucket4j per-repo Token Bucket, `head_sha` Force-Push Fencing, Transactional Outbox), `OutboxRelayScheduler` (Java 21 Virtual Threads), `PipelineSseBroadcaster` (`text/event-stream`), Stateless JWT RBAC (`ADMIN`, `SECURITY_REVIEWER`, `DEVELOPER`), and JUnit 5 + Testcontainers + WireMock integration tests.
- `vexor-ui`: Interactive Split-Screen Workbench (`react-diff-viewer-continued`), Live SSE Pipeline Telemetry stepper, and **Interactive Fix Simulator** ("Preview & Apply Patch") with real-time Risk Score recalculation.

## Running
```bash
# Start PostgreSQL 16 + pgvector and API
docker compose up --build

# Or run tests with Maven + Docker (Testcontainers + WireMock)
mvn test

# Run frontend workbench
cd vexor-ui
npm install
npm run dev
```
