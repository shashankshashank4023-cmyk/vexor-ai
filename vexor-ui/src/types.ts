export type UserRole = 'ADMIN' | 'SECURITY_REVIEWER' | 'DEVELOPER';

export type ReviewStage =
  | 'QUEUED'
  | 'PARSING'
  | 'SCANNING_STATIC'
  | 'ANALYZING_AI'
  | 'PATCH_PROPOSED'
  | 'VERIFIED'
  | 'OVERRIDDEN'
  | 'FAILED';

export interface DashboardMetricsView {
  totalPrsAudited: number;
  criticalFindings: number;
  averageSecurityScore: number;
  overrideRatePercent: number;
  activePipelineCount: number;
}

export type FindingSeverity = 'INFO' | 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';

export interface UserDto {
  id: string;
  email: string;
  githubUsername: string;
  role: UserRole;
}

export interface AuthResponse {
  accessToken: string;
  expiresInMs: number;
  user: UserDto;
}

export interface FindingView {
  id: string;
  filePath: string;
  enclosingSymbol: string | null;
  lineNumber: number;
  severity: FindingSeverity;
  cweId: string;
  owaspCategory: string;
  confidenceScore: number;
  criticVerified: boolean;
  criticNotes: string | null;
  title: string;
  explanation: string;
  unifiedPatch: string;
  riskWeight: number;
  applied: boolean;
}

export interface TelemetryView {
  id: string;
  previousStage: ReviewStage | null;
  newStage: ReviewStage;
  latencyMs: number;
  message: string;
  createdAt: string;
}

export interface ReviewDetailView {
  id: string;
  version: number;
  deliveryId: string;
  repoFullName: string;
  prNumber: number;
  prTitle: string;
  authorHandle: string;
  headSha: string;
  superseded: boolean;
  status: ReviewStage;
  securityScore: number | null;
  riskScore: number | null;
  executiveSummary: string | null;
  rawDiff: string;
  findings: FindingView[];
  telemetry: TelemetryView[];
  createdAt: string;
  updatedAt: string;
}

export interface ReviewSummaryView {
  id: string;
  repoFullName: string;
  prNumber: number;
  prTitle: string;
  authorHandle: string;
  headSha: string;
  superseded: boolean;
  status: ReviewStage;
  securityScore: number | null;
  riskScore: number | null;
  findingsCount: number;
  createdAt: string;
}
