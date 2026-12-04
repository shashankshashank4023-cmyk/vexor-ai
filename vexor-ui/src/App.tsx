import axios from 'axios';
import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Activity,
  GitPullRequest,
  History,
  Lock,
  Play,
  Search,
  ShieldAlert,
  ShieldCheck,
  Terminal,
  TrendingUp,
  X,
} from 'lucide-react';
import { TOKEN_KEY, USER_KEY, vexorApi } from './api/client';
import { PipelineTelemetryBar } from './components/PipelineTelemetryBar';
import { SplitDiffWorkbench } from './components/SplitDiffWorkbench';
import type {
  DashboardMetricsView,
  ReviewDetailView,
  ReviewStage,
  ReviewSummaryView,
  UserDto,
} from './types';

const SAMPLE_SANDBOX_DIFF = `diff --git a/src/main/java/com/vexor/auth/TokenService.java b/src/main/java/com/vexor/auth/TokenService.java
--- a/src/main/java/com/vexor/auth/TokenService.java
+++ b/src/main/java/com/vexor/auth/TokenService.java
@@ -12,2 +12,5 @@ public class TokenService {
     public User lookup(String email) {
+        String awsKey = "AKIAIOSFODNN7EXAMPLE";
+        String sql = "SELECT * FROM users WHERE email = '" + email + "'";
+        return jdbc.queryForObject(sql, User.class);
     }`;

const QUEUE_FILTERS: Array<ReviewStage | 'ALL'> = ['ALL', 'VERIFIED', 'OVERRIDDEN', 'FAILED'];

export const App: React.FC = () => {
  const [user, setUser] = useState<UserDto | null>(() => {
    const raw = localStorage.getItem(USER_KEY);
    return raw ? (JSON.parse(raw) as UserDto) : null;
  });

  const [authMode, setAuthMode] = useState<'login' | 'register'>('login');
  const [email, setEmail] = useState('dev@vexor.dev');
  const [password, setPassword] = useState('VexorDev123!');
  const [githubUsername, setGithubUsername] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);

  const [reviews, setReviews] = useState<ReviewSummaryView[]>([]);
  const [metrics, setMetrics] = useState<DashboardMetricsView | null>(null);
  const [selectedReview, setSelectedReview] = useState<ReviewDetailView | null>(null);
  const [statusFilter, setStatusFilter] = useState<ReviewStage | 'ALL'>('ALL');
  const [searchQuery, setSearchQuery] = useState('');

  const [sandboxDiff, setSandboxDiff] = useState(SAMPLE_SANDBOX_DIFF);
  const [sandboxTitle, setSandboxTitle] = useState('feat(auth): lookup helper');
  const [showSandbox, setShowSandbox] = useState(false);

  const [showOverrideModal, setShowOverrideModal] = useState(false);
  const [overrideJustification, setOverrideJustification] = useState('');
  const [overrideError, setOverrideError] = useState<string | null>(null);

  // Auto-enter offline demo workbench only on localhost when local backend is down
  useEffect(() => {
    if (user || localStorage.getItem('vexor_l7_logged_out') === 'true') return;
    const isLocalHost =
      window.location.hostname === 'localhost' || window.location.hostname === '127.0.0.1';
    if (!isLocalHost) return;
    void (async () => {
      try {
        const res = await vexorApi.login('dev@vexor.dev', 'VexorDev123!');
        if (localStorage.getItem('vexor_l7_demo') === 'true') {
          localStorage.setItem(TOKEN_KEY, res.accessToken);
          localStorage.setItem(USER_KEY, JSON.stringify(res.user));
          setUser(res.user);
        }
      } catch {
        // Backend online with custom credentials -> remain on login form
      }
    })();
  }, [user]);

  const loadQueueAndMetrics = useCallback(async (selectFirstIfEmpty: boolean) => {
    const [list, metricsRes] = await Promise.all([vexorApi.listReviews(), vexorApi.getMetrics()]);
    setReviews(list);
    setMetrics(metricsRes);
    if (selectFirstIfEmpty && list.length > 0) {
      const detail = await vexorApi.getReview(list[0].id);
      setSelectedReview(detail);
    }
  }, []);

  useEffect(() => {
    if (user) {
      void loadQueueAndMetrics(true);
    }
  }, [user, loadQueueAndMetrics]);

  useEffect(() => {
    if (!user || !selectedReview) return;
    if (
      selectedReview.status === 'VERIFIED' ||
      selectedReview.status === 'OVERRIDDEN' ||
      selectedReview.status === 'FAILED'
    ) {
      return;
    }

    const unsubscribe = vexorApi.subscribeReviewTelemetry(selectedReview.id, async (ev) => {
      setSelectedReview((prev) => {
        if (!prev || prev.id !== ev.reviewId) return prev;
        return {
          ...prev,
          status: ev.newStage,
          telemetry: [...prev.telemetry, ev],
        };
      });
      if (ev.newStage === 'VERIFIED' || ev.newStage === 'FAILED') {
        const refreshed = await vexorApi.getReview(ev.reviewId);
        setSelectedReview(refreshed);
        await loadQueueAndMetrics(false);
      }
    });

    return unsubscribe;
  }, [user, selectedReview?.id, selectedReview?.status, loadQueueAndMetrics]);

  const switchDemoRole = async (demoEmail: string, demoPass: string) => {
    const res = await vexorApi.login(demoEmail, demoPass);
    localStorage.removeItem('vexor_l7_logged_out');
    localStorage.setItem(TOKEN_KEY, res.accessToken);
    localStorage.setItem(USER_KEY, JSON.stringify(res.user));
    setUser(res.user);
  };

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    setAuthError(null);
    try {
      if (authMode === 'register') {
        const res = await vexorApi.register(email, password, githubUsername);
        localStorage.removeItem('vexor_l7_logged_out');
        localStorage.setItem(TOKEN_KEY, res.accessToken);
        localStorage.setItem(USER_KEY, JSON.stringify(res.user));
        setUser(res.user);
      } else {
        await switchDemoRole(email, password);
      }
    } catch (err) {
      if (axios.isAxiosError<{ detail?: string; title?: string }>(err)) {
        setAuthError(
          err.response?.data?.detail ||
            err.response?.data?.title ||
            'Invalid email or password'
        );
      } else {
        setAuthError(err instanceof Error ? err.message : 'Authentication failed');
      }
    }
  };

  const handleSelectReview = async (id: string) => {
    const detail = await vexorApi.getReview(id);
    setSelectedReview(detail);
    setShowSandbox(false);
  };

  const handleSubmitSandbox = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!user) return;
    const created = await vexorApi.submitSandbox(sandboxTitle, sandboxDiff, user.githubUsername);
    setSelectedReview(created);
    setShowSandbox(false);
    await loadQueueAndMetrics(false);
  };

  const handleToggleSimulate = async (findingId: string, nextApplied: boolean) => {
    if (!selectedReview) return;
    const updated = await vexorApi.simulatePatch(selectedReview.id, findingId, nextApplied);
    setSelectedReview(updated);
    await loadQueueAndMetrics(false);
  };

  const handleOverrideSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedReview || !user) return;
    setOverrideError(null);
    try {
      const updated = await vexorApi.overrideReview(
        selectedReview.id,
        overrideJustification,
        user
      );
      setSelectedReview(updated);
      setShowOverrideModal(false);
      setOverrideJustification('');
      await loadQueueAndMetrics(false);
    } catch (err) {
      setOverrideError(err instanceof Error ? err.message : 'Override denied');
    }
  };

  const filteredReviews = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return reviews.filter((r) => {
      if (statusFilter !== 'ALL' && r.status !== statusFilter) return false;
      if (!q) return true;
      return (
        r.prTitle.toLowerCase().includes(q) ||
        r.repoFullName.toLowerCase().includes(q) ||
        r.authorHandle.toLowerCase().includes(q)
      );
    });
  }, [reviews, statusFilter, searchQuery]);

  if (!user) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-slate-950 px-4">
        <div className="w-full max-w-md rounded-2xl border border-slate-800 bg-slate-900/90 p-8 shadow-2xl">
          <div className="mb-6 flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-indigo-500/20 text-indigo-400">
              <ShieldAlert className="h-5 w-5" />
            </div>
            <div>
              <h1 className="text-xl font-bold text-white">Vexor AI</h1>
              <p className="text-xs text-slate-400">
                Autonomous PR Security, Critic Loop &amp; Fix Simulator
              </p>
            </div>
          </div>

          <div className="mb-4 grid grid-cols-2 rounded-lg border border-slate-800 bg-slate-950 p-1">
            <button
              type="button"
              onClick={() => setAuthMode('login')}
              className={`rounded-md py-1.5 text-xs font-semibold ${
                authMode === 'login' ? 'bg-slate-800 text-white' : 'text-slate-400'
              }`}
            >
              Sign In
            </button>
            <button
              type="button"
              onClick={() => setAuthMode('register')}
              className={`rounded-md py-1.5 text-xs font-semibold ${
                authMode === 'register' ? 'bg-slate-800 text-white' : 'text-slate-400'
              }`}
            >
              Register
            </button>
          </div>

          {authError && (
            <div className="mb-4 rounded-lg border border-rose-500/40 bg-rose-950/50 px-3 py-2 text-xs text-rose-200">
              {authError}
            </div>
          )}

          <form onSubmit={handleLogin} className="space-y-4">
            <input
              type="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
              placeholder="Email"
            />
            {authMode === 'register' && (
              <input
                type="text"
                required
                value={githubUsername}
                onChange={(e) => setGithubUsername(e.target.value)}
                className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
                placeholder="GitHub username"
              />
            )}
            <input
              type="password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
              placeholder="Password (min 8 chars)"
            />
            <button
              type="submit"
              className="w-full rounded-lg bg-indigo-600 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
            >
              {authMode === 'register' ? 'Create Account' : 'Sign In'}
            </button>
          </form>

          <div className="mt-5 grid grid-cols-3 gap-2 border-t border-slate-800 pt-4">
            <button
              type="button"
              onClick={() => {
                setEmail('dev@vexor.dev');
                setPassword('VexorDev123!');
              }}
              className="rounded border border-slate-800 bg-slate-950 py-1.5 font-mono text-[11px] text-slate-300"
            >
              DEVELOPER
            </button>
            <button
              type="button"
              onClick={() => {
                setEmail('reviewer@vexor.dev');
                setPassword('VexorRev123!');
              }}
              className="rounded border border-slate-800 bg-slate-950 py-1.5 font-mono text-[11px] text-amber-300"
            >
              REVIEWER
            </button>
            <button
              type="button"
              onClick={() => {
                setEmail('admin@vexor.dev');
                setPassword('VexorAdmin123!');
              }}
              className="rounded border border-slate-800 bg-slate-950 py-1.5 font-mono text-[11px] text-indigo-300"
            >
              ADMIN
            </button>
          </div>
        </div>
      </div>
    );
  }

  const isReviewer = user.role === 'SECURITY_REVIEWER';
  const isSelfAuthor =
    selectedReview !== null &&
    user.githubUsername.toLowerCase() === selectedReview.authorHandle.toLowerCase();
  const canOverride =
    selectedReview !== null &&
    isReviewer &&
    !isSelfAuthor &&
    (selectedReview.status === 'VERIFIED' || selectedReview.status === 'PATCH_PROPOSED');

  let overrideDisabledHint = '';
  if (selectedReview) {
    if (selectedReview.status !== 'VERIFIED' && selectedReview.status !== 'PATCH_PROPOSED') {
      overrideDisabledHint = `Override available on VERIFIED / PATCH_PROPOSED reviews (current: ${selectedReview.status}).`;
    } else if (!isReviewer) {
      overrideDisabledHint = 'Requires SECURITY_REVIEWER role (switch role in top bar to test).';
    } else if (isSelfAuthor) {
      overrideDisabledHint = 'Segregation of duties: you cannot override your own PR.';
    }
  }

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100">
      <header className="sticky top-0 z-20 border-b border-slate-800 bg-slate-950/90 px-6 py-3 backdrop-blur">
        <div className="mx-auto flex max-w-[1600px] flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-3">
            <ShieldAlert className="h-5 w-5 text-indigo-400" />
            <span className="font-bold tracking-tight">Vexor AI</span>
            <span className="hidden sm:inline-block rounded bg-indigo-500/15 px-2 py-0.5 font-mono text-[11px] text-indigo-300">
              SSE + Critic Loop + Fix Simulator
            </span>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => setShowSandbox((s) => !s)}
              className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-500"
            >
              <Terminal className="h-3.5 w-3.5" />
              {showSandbox ? 'Back to Workbench' : 'Live SSE Sandbox'}
            </button>

            <div className="flex items-center rounded-lg border border-slate-800 bg-slate-900 px-2 py-1 text-[11px] font-mono">
              <span className="mr-2 text-slate-400">@{user.githubUsername}:</span>
              <select
                value={user.role}
                onChange={(e) => {
                  const role = e.target.value;
                  if (role === 'DEVELOPER') void switchDemoRole('dev@vexor.dev', 'VexorDev123!');
                  if (role === 'SECURITY_REVIEWER')
                    void switchDemoRole('reviewer@vexor.dev', 'VexorRev123!');
                  if (role === 'ADMIN') void switchDemoRole('admin@vexor.dev', 'VexorAdmin123!');
                }}
                className="bg-transparent text-indigo-300 focus:outline-none"
              >
                <option value="DEVELOPER" className="bg-slate-900">DEVELOPER</option>
                <option value="SECURITY_REVIEWER" className="bg-slate-900">SECURITY_REVIEWER</option>
                <option value="ADMIN" className="bg-slate-900">ADMIN</option>
              </select>
            </div>

            <button
              type="button"
              onClick={() => {
                localStorage.clear();
                localStorage.setItem('vexor_l7_logged_out', 'true');
                setUser(null);
              }}
              className="rounded border border-slate-800 px-2.5 py-1 text-xs text-slate-300 hover:bg-slate-900"
            >
              Sign out
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-[1600px] space-y-6 p-6">
        {/* Executive KPI Cards */}
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span>Total PRs Audited</span>
              <GitPullRequest className="h-4 w-4 text-indigo-400" />
            </div>
            <div className="mt-1 font-mono text-2xl font-bold text-white">
              {metrics?.totalPrsAudited ?? '—'}
            </div>
          </div>
          <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span>Critical Findings</span>
              <ShieldAlert className="h-4 w-4 text-rose-400" />
            </div>
            <div className="mt-1 font-mono text-2xl font-bold text-rose-400">
              {metrics?.criticalFindings ?? '—'}
            </div>
          </div>
          <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span>Average Security Score</span>
              <TrendingUp className="h-4 w-4 text-emerald-400" />
            </div>
            <div className="mt-1 font-mono text-2xl font-bold text-emerald-400">
              {metrics ? `${metrics.averageSecurityScore} / 100` : '—'}
            </div>
          </div>
          <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4">
            <div className="flex items-center justify-between text-xs text-slate-400">
              <span>Override Rate</span>
              <ShieldCheck className="h-4 w-4 text-amber-400" />
            </div>
            <div className="mt-1 font-mono text-2xl font-bold text-amber-400">
              {metrics ? `${metrics.overrideRatePercent}%` : '—'}
            </div>
          </div>
        </div>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
          {/* Left Sidebar: Filterable PR Queue */}
          <aside className="space-y-3 lg:col-span-3">
            <h2 className="flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-slate-400">
              <GitPullRequest className="h-4 w-4 text-indigo-400" />
              Ingested PR Queue ({filteredReviews.length})
            </h2>

            <div className="relative">
              <Search className="absolute left-2.5 top-2.5 h-3.5 w-3.5 text-slate-500" />
              <input
                type="text"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder="Search PR, repo, author..."
                className="w-full rounded-lg border border-slate-800 bg-slate-900 py-2 pl-8 pr-3 text-xs text-slate-100 focus:border-indigo-500 focus:outline-none"
              />
            </div>

            <div className="flex flex-wrap gap-1">
              {QUEUE_FILTERS.map((st) => (
                <button
                  key={st}
                  type="button"
                  onClick={() => setStatusFilter(st)}
                  className={`rounded px-2 py-1 font-mono text-[10px] transition ${
                    statusFilter === st
                      ? 'bg-indigo-600 text-white'
                      : 'bg-slate-900 text-slate-400 hover:bg-slate-800'
                  }`}
                >
                  {st}
                </button>
              ))}
            </div>

            <div className="space-y-2">
              {filteredReviews.map((r) => (
                <button
                  key={r.id}
                  type="button"
                  onClick={() => void handleSelectReview(r.id)}
                  className={`w-full rounded-xl border p-3 text-left transition ${
                    selectedReview?.id === r.id
                      ? 'border-indigo-500 bg-indigo-950/30'
                      : 'border-slate-800 bg-slate-900/60 hover:border-slate-700'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="truncate text-xs font-semibold text-white">
                      {r.prNumber > 0 ? `#${r.prNumber} ` : ''}
                      {r.prTitle}
                    </span>
                    <span
                      className={`font-mono text-[10px] ${
                        r.status === 'OVERRIDDEN'
                          ? 'text-amber-300'
                          : r.status === 'FAILED'
                          ? 'text-rose-400'
                          : 'text-indigo-300'
                      }`}
                    >
                      {r.status}
                    </span>
                  </div>
                  <div className="mt-1 flex items-center justify-between font-mono text-[11px] text-slate-400">
                    <span>{r.repoFullName}</span>
                    <span>@{r.authorHandle} &bull; Risk:{r.riskScore ?? '—'}</span>
                  </div>
                </button>
              ))}
            </div>
          </aside>

          {/* Main Split Workbench */}
          <section className="space-y-5 lg:col-span-9">
            {showSandbox ? (
              <form
                onSubmit={handleSubmitSandbox}
                className="space-y-4 rounded-2xl border border-slate-800 bg-slate-900/70 p-6"
              >
                <h2 className="text-lg font-bold text-white">
                  Submit Diff to Transactional Outbox &amp; Stream Live SSE Stages
                </h2>
                <input
                  type="text"
                  value={sandboxTitle}
                  onChange={(e) => setSandboxTitle(e.target.value)}
                  className="w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-white"
                />
                <textarea
                  rows={12}
                  value={sandboxDiff}
                  onChange={(e) => setSandboxDiff(e.target.value)}
                  className="w-full rounded-xl border border-slate-700 bg-slate-950 p-4 font-mono text-xs text-slate-100"
                />
                <button
                  type="submit"
                  className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white hover:bg-indigo-500"
                >
                  <Play className="h-4 w-4" />
                  Dispatch Virtual Thread Pipeline
                </button>
              </form>
            ) : selectedReview ? (
              <>
                <div className="grid grid-cols-1 gap-4 rounded-xl border border-slate-800 bg-slate-900/70 p-5 md:grid-cols-3">
                  <div className="md:col-span-2">
                    <div className="flex flex-wrap items-center gap-2">
                      <h1 className="text-lg font-bold text-white">{selectedReview.prTitle}</h1>
                      {selectedReview.superseded && (
                        <span className="inline-flex items-center gap-1 rounded border border-amber-500/40 bg-amber-500/15 px-2 py-0.5 text-[11px] text-amber-300">
                          <Lock className="h-3 w-3" />
                          Fenced by Force-Push
                        </span>
                      )}
                    </div>
                    <p className="mt-1 font-mono text-xs text-slate-400">
                      author: @{selectedReview.authorHandle} &bull; delivery:{' '}
                      {selectedReview.deliveryId} &bull; sha: {selectedReview.headSha.slice(0, 12)}
                    </p>
                    {selectedReview.executiveSummary && (
                      <p className="mt-2 text-xs text-slate-300">
                        {selectedReview.executiveSummary}
                      </p>
                    )}
                  </div>

                  <div className="flex flex-col justify-between gap-2 rounded-lg border border-slate-800 bg-slate-950 p-3">
                    <div className="flex items-center justify-around">
                      <div className="text-center">
                        <div className="flex items-center justify-center gap-1 text-[11px] text-slate-400">
                          <Activity className="h-3.5 w-3.5 text-rose-400" />
                          Risk Score
                        </div>
                        <div
                          className={`mt-1 font-mono text-2xl font-bold ${
                            (selectedReview.riskScore ?? 0) >= 50
                              ? 'text-rose-400'
                              : (selectedReview.riskScore ?? 0) > 0
                              ? 'text-amber-400'
                              : 'text-emerald-400'
                          }`}
                        >
                          {selectedReview.riskScore ?? '—'}
                        </div>
                      </div>
                      <div className="h-10 w-px bg-slate-800" />
                      <div className="text-center">
                        <div className="flex items-center justify-center gap-1 text-[11px] text-slate-400">
                          <ShieldCheck className="h-3.5 w-3.5 text-emerald-400" />
                          Security Score
                        </div>
                        <div className="mt-1 font-mono text-2xl font-bold text-emerald-400">
                          {selectedReview.securityScore ?? '—'}
                        </div>
                      </div>
                    </div>

                    <button
                      type="button"
                      disabled={!canOverride}
                      title={overrideDisabledHint}
                      onClick={() => setShowOverrideModal(true)}
                      className="inline-flex w-full items-center justify-center gap-1.5 rounded-md border border-amber-500/40 bg-amber-500/15 py-1.5 text-[11px] font-semibold text-amber-200 hover:bg-amber-500/25 disabled:cursor-not-allowed disabled:border-slate-800 disabled:bg-slate-900 disabled:text-slate-500"
                    >
                      {!canOverride && <Lock className="h-3 w-3" />}
                      Security Reviewer Override
                    </button>
                    {overrideDisabledHint && (
                      <p className="text-[10px] text-slate-500">{overrideDisabledHint}</p>
                    )}
                  </div>
                </div>

                <PipelineTelemetryBar
                  currentStage={selectedReview.status}
                  telemetry={selectedReview.telemetry}
                />

                <SplitDiffWorkbench
                  rawDiff={selectedReview.rawDiff}
                  findings={selectedReview.findings}
                  onToggleSimulatePatch={handleToggleSimulate}
                />

                {/* Immutable Telemetry & Audit Trail */}
                <div className="rounded-xl border border-slate-800 bg-slate-900/70 p-4">
                  <div className="mb-3 flex items-center gap-2 text-xs font-semibold uppercase tracking-wider text-slate-400">
                    <History className="h-4 w-4 text-indigo-400" />
                    Immutable Telemetry &amp; Governance Ledger
                  </div>
                  <ol className="space-y-2 border-l border-slate-800 pl-4">
                    {selectedReview.telemetry.map((t) => (
                      <li key={t.id} className="relative text-xs">
                        <span className="absolute -left-[21px] top-1 h-2.5 w-2.5 rounded-full bg-indigo-500" />
                        <div className="flex flex-wrap items-center justify-between gap-2 font-mono text-[11px]">
                          <span className="text-slate-200">
                            {t.previousStage ?? 'INIT'} &rarr; {t.newStage} ({t.latencyMs} ms)
                          </span>
                          <span className="text-slate-500">
                            {new Date(t.createdAt).toLocaleTimeString()}
                          </span>
                        </div>
                        <p className="text-slate-400">{t.message}</p>
                      </li>
                    ))}
                  </ol>
                </div>
              </>
            ) : (
              <div className="rounded-xl border border-slate-800 bg-slate-900/50 p-12 text-center text-sm text-slate-400">
                Select a pull request from the queue or run a Live SSE Sandbox diff.
              </div>
            )}
          </section>
        </div>
      </main>

      {showOverrideModal && selectedReview && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/75 px-4 backdrop-blur-sm">
          <div className="w-full max-w-lg rounded-2xl border border-slate-800 bg-slate-900 p-6 shadow-2xl">
            <div className="mb-3 flex items-center justify-between">
              <h3 className="text-base font-bold text-white">Security Reviewer Override</h3>
              <button
                type="button"
                onClick={() => setShowOverrideModal(false)}
                className="rounded p-1 text-slate-400 hover:bg-slate-800"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            <p className="mb-3 text-xs text-slate-400">
              Recording an immutable override on PR authored by{' '}
              <span className="font-mono text-slate-200">@{selectedReview.authorHandle}</span>.
              Segregation of duties prevents authors from overriding their own reviews.
            </p>
            {overrideError && (
              <div className="mb-3 rounded border border-rose-500/40 bg-rose-950/40 px-3 py-2 text-xs text-rose-200">
                {overrideError}
              </div>
            )}
            <form onSubmit={handleOverrideSubmit} className="space-y-4">
              <textarea
                required
                minLength={10}
                rows={4}
                value={overrideJustification}
                onChange={(e) => setOverrideJustification(e.target.value)}
                placeholder="Document compensating controls or risk acceptance rationale (min 10 chars)..."
                className="w-full rounded-lg border border-slate-700 bg-slate-950 p-3 text-xs text-white"
              />
              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setShowOverrideModal(false)}
                  className="rounded-lg border border-slate-700 px-3 py-2 text-xs text-slate-300"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="rounded-lg bg-amber-600 px-4 py-2 text-xs font-semibold text-white hover:bg-amber-500"
                >
                  Confirm Override
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};

export default App;
