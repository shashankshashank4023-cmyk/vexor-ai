import type {
  AuthResponse,
  DashboardMetricsView,
  FindingView,
  ReviewDetailView,
  ReviewStage,
  ReviewSummaryView,
  TelemetryView,
  UserDto,
} from '../types';

const DEMO_USERS: Array<UserDto & { password: string }> = [
  {
    id: '11111111-1111-1111-1111-111111111111',
    email: 'dev@vexor.dev',
    password: 'VexorDev123!',
    githubUsername: 'alex-dev',
    role: 'DEVELOPER',
  },
  {
    id: '22222222-2222-2222-2222-222222222222',
    email: 'reviewer@vexor.dev',
    password: 'VexorRev123!',
    githubUsername: 'maya-sec',
    role: 'SECURITY_REVIEWER',
  },
  {
    id: '33333333-3333-3333-3333-333333333333',
    email: 'admin@vexor.dev',
    password: 'VexorAdmin123!',
    githubUsername: 'vexor-admin',
    role: 'ADMIN',
  },
];

const INITIAL_DETAIL: ReviewDetailView = {
  id: 'e7000000-0000-0000-0000-000000000201',
  version: 6,
  deliveryId: 'gh-delivery-8f92a11c',
  repoFullName: 'vexor-org/payment-gateway',
  prNumber: 201,
  prTitle: 'feat(payments): dynamic merchant query + S3 webhook signing',
  authorHandle: 'alex-dev',
  headSha: 'c4e91a7b2d8f0123456789abcdef0123456789ab',
  superseded: false,
  status: 'VERIFIED',
  securityScore: 12,
  riskScore: 88,
  executiveSummary:
    'Fast-path Shannon entropy scanner flagged an AWS Access Key (CWE-798), and pgvector RAG + Critic Loop confirmed SQL Injection (CWE-89) and N+1 queries (CWE-1049). Valid git-apply patches generated.',
  rawDiff: `diff --git a/src/main/java/com/vexor/payments/MerchantDao.java b/src/main/java/com/vexor/payments/MerchantDao.java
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
+    }`,
  findings: [
    {
      id: 'f201-1',
      filePath: 'src/main/java/com/vexor/payments/MerchantDao.java',
      enclosingSymbol: 'MerchantDao#findByEmail',
      lineNumber: 19,
      severity: 'CRITICAL',
      cweId: 'CWE-798',
      owaspCategory: 'A07:2021-Identification and Authentication Failures',
      confidenceScore: 0.99,
      criticVerified: true,
      criticNotes: 'Deterministic fast-path regex signature: AWS_ACCESS_KEY',
      title: 'Hardcoded AWS Access Key ID',
      explanation: 'Static AWS IAM access key literal embedded directly inside MerchantDao#findByEmail.',
      unifiedPatch: `--- a/src/main/java/com/vexor/payments/MerchantDao.java
+++ b/src/main/java/com/vexor/payments/MerchantDao.java
@@ -19,1 +19,1 @@
-        String awsKey = "AKIAIOSFODNN7EXAMPLE";
+        String awsKey = System.getenv("AWS_ACCESS_KEY_ID");`,
      riskWeight: 45,
      applied: false,
    },
    {
      id: 'f201-2',
      filePath: 'src/main/java/com/vexor/payments/MerchantDao.java',
      enclosingSymbol: 'MerchantDao#findByEmail',
      lineNumber: 20,
      severity: 'HIGH',
      cweId: 'CWE-89',
      owaspCategory: 'A03:2021-Injection',
      confidenceScore: 0.94,
      criticVerified: true,
      criticNotes: 'Confirmed untrusted email parameter concatenated into SQL sink.',
      title: 'SQL Injection via String Concatenation',
      explanation: 'Unsanitized string concatenation in SQL query allows arbitrary SQL command execution.',
      unifiedPatch: `--- a/src/main/java/com/vexor/payments/MerchantDao.java
+++ b/src/main/java/com/vexor/payments/MerchantDao.java
@@ -20,1 +20,1 @@
-        String sql = "SELECT * FROM merchants WHERE email = '" + email + "'";
+        String sql = "SELECT * FROM merchants WHERE email = ?"; // Bind email via PreparedStatement`,
      riskWeight: 28,
      applied: false,
    },
    {
      id: 'f201-3',
      filePath: 'src/main/java/com/vexor/payments/MerchantDao.java',
      enclosingSymbol: 'MerchantDao#syncAll',
      lineNumber: 25,
      severity: 'MEDIUM',
      cweId: 'CWE-1049',
      owaspCategory: 'A04:2021-Insecure Design',
      confidenceScore: 0.89,
      criticVerified: true,
      criticNotes: 'Critic Loop (<0.85 primary) confirmed sequential DB roundtrips inside loop.',
      title: 'N+1 Database Query Inside Loop',
      explanation: 'Calling findById() per element triggers O(N) SQL roundtrips under load.',
      unifiedPatch: `--- a/src/main/java/com/vexor/payments/MerchantDao.java
+++ b/src/main/java/com/vexor/payments/MerchantDao.java
@@ -25,1 +25,1 @@
-            merchantRepository.findById(id).ifPresent(this::pushToLedger);
+            // Batch via merchantRepository.findAllById(ids).forEach(this::pushToLedger);`,
      riskWeight: 15,
      applied: false,
    },
  ],
  telemetry: [
    {
      id: 't-1',
      previousStage: null,
      newStage: 'QUEUED',
      latencyMs: 0,
      message: 'Webhook ingested (<12ms) via Transactional Outbox',
      createdAt: new Date(Date.now() - 40_000).toISOString(),
    },
    {
      id: 't-2',
      previousStage: 'QUEUED',
      newStage: 'PARSING',
      latencyMs: 3,
      message: 'Mapped 2 AST scopes (MerchantDao#findByEmail, MerchantDao#syncAll)',
      createdAt: new Date(Date.now() - 39_000).toISOString(),
    },
    {
      id: 't-3',
      previousStage: 'PARSING',
      newStage: 'SCANNING_STATIC',
      latencyMs: 2,
      message: 'Fast-path Shannon entropy + regex scanner flagged 2 hits',
      createdAt: new Date(Date.now() - 38_000).toISOString(),
    },
    {
      id: 't-4',
      previousStage: 'SCANNING_STATIC',
      newStage: 'ANALYZING_AI',
      latencyMs: 640,
      message: 'pgvector CWE Top 25 RAG + Self-Correction Critic Loop verified 3 findings',
      createdAt: new Date(Date.now() - 37_000).toISOString(),
    },
    {
      id: 't-5',
      previousStage: 'ANALYZING_AI',
      newStage: 'PATCH_PROPOSED',
      latencyMs: 18,
      message: 'Generated 3 git-apply unified remediation patches',
      createdAt: new Date(Date.now() - 36_500).toISOString(),
    },
    {
      id: 't-6',
      previousStage: 'PATCH_PROPOSED',
      newStage: 'VERIFIED',
      latencyMs: 4,
      message: 'Pipeline verification finalized (riskScore=88, securityScore=12)',
      createdAt: new Date(Date.now() - 36_000).toISOString(),
    },
  ],
  createdAt: new Date(Date.now() - 40_000).toISOString(),
  updatedAt: new Date(Date.now() - 36_000).toISOString(),
};

let store: ReviewDetailView[] = [
  structuredClone(INITIAL_DETAIL),
  {
    id: 'e7000000-0000-0000-0000-000000000200',
    version: 5,
    deliveryId: 'gh-delivery-4a12b90e',
    repoFullName: 'vexor-org/auth-service',
    prNumber: 200,
    prTitle: 'security(hmac): constant-time webhook digest comparison',
    authorHandle: 'maya-sec',
    headSha: '9a8b7c6d5e4f3a2b1c0d9e8f7a6b5c4d3e2f1a0b',
    superseded: false,
    status: 'VERIFIED',
    securityScore: 100,
    riskScore: 0,
    executiveSummary:
      'Verified constant-time MessageDigest.isEqual signature check across webhook payload bytes. Zero vulnerabilities found.',
    rawDiff: `diff --git a/src/main/java/com/vexor/auth/HmacVerifier.java b/src/main/java/com/vexor/auth/HmacVerifier.java
--- a/src/main/java/com/vexor/auth/HmacVerifier.java
+++ b/src/main/java/com/vexor/auth/HmacVerifier.java
@@ -10,3 +10,3 @@ public class HmacVerifier {
     public boolean verify(byte[] expected, byte[] actual) {
-        return Arrays.equals(expected, actual);
+        return MessageDigest.isEqual(expected, actual);
     }`,
    findings: [],
    telemetry: [
      {
        id: 't-200-1',
        previousStage: null,
        newStage: 'QUEUED',
        latencyMs: 0,
        message: 'Ingested via Transactional Outbox',
        createdAt: new Date(Date.now() - 300_000).toISOString(),
      },
      {
        id: 't-200-2',
        previousStage: 'ANALYZING_AI',
        newStage: 'VERIFIED',
        latencyMs: 310,
        message: 'pgvector CWE Top 25 RAG verified clean change (riskScore=0)',
        createdAt: new Date(Date.now() - 298_000).toISOString(),
      },
    ],
    createdAt: new Date(Date.now() - 300_000).toISOString(),
    updatedAt: new Date(Date.now() - 298_000).toISOString(),
  },
  {
    id: 'e7000000-0000-0000-0000-000000000199',
    version: 3,
    deliveryId: 'gh-delivery-1f77c33a',
    repoFullName: 'vexor-org/checkout-ui',
    prNumber: 199,
    prTitle: 'fix(xss): sanitize user profile bio HTML sink',
    authorHandle: 'alex-dev',
    headSha: '11223344556677889900aabbccddeeff00112233',
    superseded: true,
    status: 'FAILED',
    securityScore: 72,
    riskScore: 28,
    executiveSummary:
      'Stale worker aborted by Force-Push Fence when newer commit sha arrived on synchronize webhook.',
    rawDiff: `diff --git a/src/ProfileBio.tsx b/src/ProfileBio.tsx
--- a/src/ProfileBio.tsx
+++ b/src/ProfileBio.tsx
@@ -5,2 +5,2 @@ export function ProfileBio({ html }: { html: string }) {
+  return <div dangerouslySetInnerHTML={{ __html: html }} />;
 }`,
    findings: [
      {
        id: 'f199-1',
        filePath: 'src/ProfileBio.tsx',
        enclosingSymbol: 'ProfileBio',
        lineNumber: 6,
        severity: 'HIGH',
        cweId: 'CWE-79',
        owaspCategory: 'A03:2021-Injection',
        confidenceScore: 0.96,
        criticVerified: true,
        criticNotes: 'Confirmed unsanitized HTML sink.',
        title: 'Reflected/Stored XSS via dangerouslySetInnerHTML',
        explanation: 'Untrusted HTML string rendered directly into DOM sink.',
        unifiedPatch: `--- a/src/ProfileBio.tsx\n+++ b/src/ProfileBio.tsx\n@@ -6,1 +6,1 @@\n+  return <div>{html}</div>;`,
        riskWeight: 28,
        applied: false,
      },
    ],
    telemetry: [
      {
        id: 't-199-1',
        previousStage: 'ANALYZING_AI',
        newStage: 'FAILED',
        latencyMs: 42,
        message: 'Cancelled by Force-Push Fence (superseded by newer head_sha)',
        createdAt: new Date(Date.now() - 600_000).toISOString(),
      },
    ],
    createdAt: new Date(Date.now() - 605_000).toISOString(),
    updatedAt: new Date(Date.now() - 600_000).toISOString(),
  },
];
const listeners = new Map<string, Set<(ev: TelemetryView & { reviewId: string }) => void>>();

function notifySse(reviewId: string, event: TelemetryView): void {
  const subs = listeners.get(reviewId);
  if (subs) {
    subs.forEach((cb) => cb({ ...event, reviewId }));
  }
}

export const mockEngine = {
  login(email: string, password: string): AuthResponse {
    const user = DEMO_USERS.find((u) => u.email === email.trim().toLowerCase());
    if (!user || user.password !== password) {
      throw new Error('Invalid demo credentials. Use one of the demo personas.');
    }
    const { password: _pw, ...dto } = user;
    return {
      accessToken: 'demo-jwt-' + dto.role,
      expiresInMs: 86_400_000,
      user: dto,
    };
  },

  register(email: string, password: string, githubUsername: string): AuthResponse {
    const normalized = email.trim().toLowerCase();
    if (DEMO_USERS.some((u) => u.email === normalized)) {
      throw new Error('Email already registered: ' + normalized);
    }
    const created = {
      id: crypto.randomUUID(),
      email: normalized,
      password,
      githubUsername: githubUsername.trim(),
      role: 'DEVELOPER' as const,
    };
    DEMO_USERS.push(created);
    const { password: _pw, ...dto } = created;
    return {
      accessToken: 'demo-jwt-' + dto.role,
      expiresInMs: 86_400_000,
      user: dto,
    };
  },

  list(): ReviewSummaryView[] {
    return store.map((r) => ({
      id: r.id,
      repoFullName: r.repoFullName,
      prNumber: r.prNumber,
      prTitle: r.prTitle,
      authorHandle: r.authorHandle,
      headSha: r.headSha,
      superseded: r.superseded,
      status: r.status,
      securityScore: r.securityScore,
      riskScore: r.riskScore,
      findingsCount: r.findings.length,
      createdAt: r.createdAt,
    }));
  },

  detail(id: string): ReviewDetailView {
    const found = store.find((r) => r.id === id);
    if (!found) throw new Error('Review not found: ' + id);
    return structuredClone(found);
  },

  subscribeReviewSse(
    reviewId: string,
    onEvent: (ev: TelemetryView & { reviewId: string }) => void
  ): () => void {
    const set = listeners.get(reviewId) ?? new Set();
    set.add(onEvent);
    listeners.set(reviewId, set);
    return () => {
      set.delete(onEvent);
    };
  },

  submitSandbox(title: string, rawDiff: string, authorHandle: string): ReviewDetailView {
    const id = crypto.randomUUID();
    const now = new Date().toISOString();
    const queuedEvent: TelemetryView = {
      id: crypto.randomUUID(),
      previousStage: null,
      newStage: 'QUEUED',
      latencyMs: 0,
      message: 'Ingested via Transactional Outbox',
      createdAt: now,
    };
    const item: ReviewDetailView = {
      id,
      version: 0,
      deliveryId: 'sandbox-' + id.slice(0, 8),
      repoFullName: 'sandbox',
      prNumber: 0,
      prTitle: title || 'Vexor AI Sandbox Audit',
      authorHandle,
      headSha: id.replace(/-/g, '').slice(0, 12),
      superseded: false,
      status: 'QUEUED',
      securityScore: null,
      riskScore: null,
      executiveSummary: null,
      rawDiff,
      findings: [],
      telemetry: [queuedEvent],
      createdAt: now,
      updatedAt: now,
    };
    store = [item, ...store];

    const step = (
      delayMs: number,
      prev: ReviewStage,
      next: ReviewStage,
      latencyMs: number,
      msg: string,
      mutate?: (r: ReviewDetailView) => void
    ) => {
      window.setTimeout(() => {
        const target = store.find((x) => x.id === id);
        if (!target) return;
        target.status = next;
        target.version += 1;
        target.updatedAt = new Date().toISOString();
        if (mutate) mutate(target);
        const ev: TelemetryView = {
          id: crypto.randomUUID(),
          previousStage: prev,
          newStage: next,
          latencyMs,
          message: msg,
          createdAt: target.updatedAt,
        };
        target.telemetry.push(ev);
        notifySse(id, ev);
      }, delayMs);
    };

    step(400, 'QUEUED', 'PARSING', 4, 'Unified diff parsed and mapped to enclosing AST symbols');
    step(900, 'PARSING', 'SCANNING_STATIC', 3, 'Fast-path Shannon entropy & regex scan complete');
    step(1500, 'SCANNING_STATIC', 'ANALYZING_AI', 520, 'pgvector CWE Top 25 RAG + Critic Loop completed');
    step(2000, 'ANALYZING_AI', 'PATCH_PROPOSED', 14, 'Generated git-apply remediation patches', (r) => {
      const generated: FindingView[] = [];
      const lines = rawDiff.split('\n');
      let lineNum = 1;
      lines.forEach((l) => {
        if (l.startsWith('+') && !l.startsWith('+++')) {
          const code = l.slice(1);
          if (/AKIA[0-9A-Z]{16}/.test(code)) {
            generated.push({
              id: crypto.randomUUID(),
              filePath: 'sandbox/Snippet.java',
              enclosingSymbol: 'Snippet#handler',
              lineNumber: lineNum,
              severity: 'CRITICAL',
              cweId: 'CWE-798',
              owaspCategory: 'A07:2021-Auth Failures',
              confidenceScore: 0.99,
              criticVerified: true,
              criticNotes: 'Deterministic AWS access key pattern matched.',
              title: 'Hardcoded AWS Key',
              explanation: 'Hardcoded AWS credential detected in sandbox diff.',
              unifiedPatch: `--- a/sandbox/Snippet.java\n+++ b/sandbox/Snippet.java\n@@ -${lineNum},1 +${lineNum},1 @@\n-${code}\n+        String awsKey = System.getenv("AWS_ACCESS_KEY_ID");`,
              riskWeight: 45,
              applied: false,
            });
          } else if (/SELECT\s+.*['"]\s*\+/i.test(code)) {
            generated.push({
              id: crypto.randomUUID(),
              filePath: 'sandbox/Snippet.java',
              enclosingSymbol: 'Snippet#handler',
              lineNumber: lineNum,
              severity: 'HIGH',
              cweId: 'CWE-89',
              owaspCategory: 'A03:2021-Injection',
              confidenceScore: 0.92,
              criticVerified: true,
              criticNotes: 'Critic Loop confirmed untrusted SQL string concatenation.',
              title: 'SQL Injection',
              explanation: 'Dynamic SQL string concatenation allows injection.',
              unifiedPatch: `--- a/sandbox/Snippet.java\n+++ b/sandbox/Snippet.java\n@@ -${lineNum},1 +${lineNum},1 @@\n-${code}\n+        String sql = "SELECT * FROM users WHERE email = ?";`,
              riskWeight: 28,
              applied: false,
            });
          }
          lineNum++;
        }
      });
      if (generated.length === 0) {
        generated.push({
          id: crypto.randomUUID(),
          filePath: 'sandbox/Snippet.java',
          enclosingSymbol: 'Snippet#handler',
          lineNumber: 1,
          severity: 'MEDIUM',
          cweId: 'CWE-20',
          owaspCategory: 'A04:2021-Insecure Design',
          confidenceScore: 0.87,
          criticVerified: true,
          criticNotes: 'Critic Loop verified input validation recommendation.',
          title: 'Missing Input Boundary Validation',
          explanation: 'Recommend strict schema validation on external inputs.',
          unifiedPatch: `--- a/sandbox/Snippet.java\n+++ b/sandbox/Snippet.java\n@@ -1,1 +1,1 @@\n-// raw input\n+// Validate input bounds prior to processing`,
          riskWeight: 15,
          applied: false,
        });
      }
      r.findings = generated;
      const risk = Math.min(100, generated.reduce((s, f) => s + f.riskWeight, 0));
      r.riskScore = risk;
      r.securityScore = 100 - risk;
      r.executiveSummary = `Completed hybrid + critic scan with ${generated.length} finding(s).`;
    });
    step(2400, 'PATCH_PROPOSED', 'VERIFIED', 2, 'Verification complete; interactive Fix Simulator ready');

    return structuredClone(item);
  },

  simulatePatch(reviewId: string, findingId: string, applied: boolean): ReviewDetailView {
    const r = store.find((x) => x.id === reviewId);
    if (!r) throw new Error('Review not found');
    const f = r.findings.find((item) => item.id === findingId);
    if (!f) throw new Error('Finding not found');
    f.applied = applied;
    const remaining = r.findings
      .filter((item) => !item.applied)
      .reduce((sum, item) => sum + item.riskWeight, 0);
    r.riskScore = Math.min(100, Math.max(0, remaining));
    r.securityScore = 100 - r.riskScore;
    return structuredClone(r);
  },

  getMetrics(): DashboardMetricsView {
    const total = store.length;
    const critical = store.reduce(
      (sum, r) => sum + r.findings.filter((f) => f.severity === 'CRITICAL').length,
      0
    );
    const scored = store.filter((r) => r.securityScore !== null);
    const avg =
      scored.length === 0
        ? 0
        : scored.reduce((sum, r) => sum + (r.securityScore ?? 0), 0) / scored.length;
    const overridden = store.filter((r) => r.status === 'OVERRIDDEN').length;
    const verified = store.filter((r) => r.status === 'VERIFIED').length;
    const active = store.filter(
      (r) => r.status !== 'VERIFIED' && r.status !== 'OVERRIDDEN' && r.status !== 'FAILED'
    ).length;
    const denom = overridden + verified;
    return {
      totalPrsAudited: total,
      criticalFindings: critical,
      averageSecurityScore: Math.round(avg * 10) / 10,
      overrideRatePercent: denom === 0 ? 0 : Math.round((overridden * 1000) / denom) / 10,
      activePipelineCount: active,
    };
  },

  overrideReview(reviewId: string, justification: string, reviewer: UserDto): ReviewDetailView {
    if (reviewer.role !== 'SECURITY_REVIEWER') {
      throw new Error('Access Denied: requires SECURITY_REVIEWER role');
    }
    const r = store.find((x) => x.id === reviewId);
    if (!r) throw new Error('Review not found');
    if (r.authorHandle.toLowerCase() === reviewer.githubUsername.toLowerCase()) {
      throw new Error(
        `Segregation of duties violation: PR author '${reviewer.githubUsername}' cannot override their own review`
      );
    }
    if (r.status !== 'VERIFIED' && r.status !== 'PATCH_PROPOSED') {
      throw new Error(`Invalid state transition from ${r.status} to OVERRIDDEN`);
    }
    const prev = r.status;
    r.status = 'OVERRIDDEN';
    r.version += 1;
    r.updatedAt = new Date().toISOString();
    r.telemetry.push({
      id: crypto.randomUUID(),
      previousStage: prev,
      newStage: 'OVERRIDDEN',
      latencyMs: 0,
      message: `Security Reviewer Override (${reviewer.githubUsername}): ${justification.trim()}`,
      createdAt: r.updatedAt,
    });
    return structuredClone(r);
  },
};
