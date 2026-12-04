import React, { useState } from 'react';
import {
  AlertCircle,
  ArrowRight,
  CheckCircle2,
  Eye,
  EyeOff,
  GitBranch,
  Lock,
  Shield,
  Terminal,
} from 'lucide-react';

interface LoginViewProps {
  onLogin: (email: string, password: string) => Promise<void>;
  onRegister: (email: string, password: string, githubUsername: string) => Promise<void>;
}

const DEMO_PERSONAS = [
  {
    label: 'Developer',
    handle: '@alex-dev',
    email: 'dev@vexor.dev',
    password: 'VexorDev123!',
  },
  {
    label: 'Security Reviewer',
    handle: '@maya-sec',
    email: 'reviewer@vexor.dev',
    password: 'VexorRev123!',
  },
  {
    label: 'Admin',
    handle: '@vexor-admin',
    email: 'admin@vexor.dev',
    password: 'VexorAdmin123!',
  },
] as const;

export const LoginView: React.FC<LoginViewProps> = ({ onLogin, onRegister }) => {
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [email, setEmail] = useState('dev@vexor.dev');
  const [password, setPassword] = useState('VexorDev123!');
  const [githubUsername, setGithubUsername] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      if (mode === 'register') {
        await onRegister(email, password, githubUsername);
      } else {
        await onLogin(email, password);
      }
    } catch (err) {
      setError(
        err instanceof Error ? err.message : 'Authentication failed. Check your credentials.'
      );
    } finally {
      setSubmitting(false);
    }
  };

  const selectPersona = (demoEmail: string, demoPassword: string) => {
    setMode('login');
    setEmail(demoEmail);
    setPassword(demoPassword);
    setError(null);
  };

  return (
    <div className="relative flex min-h-screen bg-black text-white selection:bg-white selection:text-black">
      {/* Subtle monochrome hairline grid */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 bg-[linear-gradient(to_right,#18181b_1px,transparent_1px),linear-gradient(to_bottom,#18181b_1px,transparent_1px)] bg-[size:48px_48px] opacity-35"
      />

      <div className="relative z-10 mx-auto flex w-full max-w-6xl flex-col justify-center px-6 py-12 lg:grid lg:grid-cols-12 lg:items-center lg:gap-16">
        {/* Left Editorial Column */}
        <div className="mb-10 lg:col-span-6 lg:mb-0">
          <div className="inline-flex items-center gap-3">
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-white text-black">
              <Shield className="h-5 w-5 stroke-[2.25]" />
            </div>
            <span className="text-lg font-semibold tracking-tight text-white">Vexor AI</span>
            <span className="rounded-full border border-zinc-800 bg-zinc-950 px-2.5 py-0.5 font-mono text-[11px] text-zinc-400">
              v2.0
            </span>
          </div>

          <h1 className="mt-8 text-3xl font-semibold tracking-tight text-white sm:text-4xl lg:text-[42px] lg:leading-[1.12]">
            Autonomous pull request security &amp; architecture review.
          </h1>
          <p className="mt-4 max-w-lg text-sm leading-relaxed text-zinc-400 sm:text-base">
            Deterministic static verification, pgvector CWE intelligence, and self-correcting AI
            patch generation—engineered for zero-trust developer workflows.
          </p>

          <div className="mt-10 space-y-4 border-t border-zinc-800/80 pt-8">
            <div className="flex items-start gap-3.5">
              <div className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-md border border-zinc-800 bg-zinc-950 text-zinc-200">
                <Terminal className="h-3.5 w-3.5" />
              </div>
              <div>
                <h2 className="text-sm font-medium text-white">
                  Hybrid Static + Critic Loop Engine
                </h2>
                <p className="mt-0.5 text-xs leading-relaxed text-zinc-400">
                  AST diff hunk mapping, Shannon-entropy secret detection, and secondary critic
                  validation eliminate hallucinated line numbers.
                </p>
              </div>
            </div>

            <div className="flex items-start gap-3.5">
              <div className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-md border border-zinc-800 bg-zinc-950 text-zinc-200">
                <GitBranch className="h-3.5 w-3.5" />
              </div>
              <div>
                <h2 className="text-sm font-medium text-white">
                  Transactional Outbox &amp; Force-Push Fencing
                </h2>
                <p className="mt-0.5 text-xs leading-relaxed text-zinc-400">
                  Constant-time HMAC webhook ingestion with automatic cancellation of superseded
                  commit workers.
                </p>
              </div>
            </div>

            <div className="flex items-start gap-3.5">
              <div className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-md border border-zinc-800 bg-zinc-950 text-zinc-200">
                <Lock className="h-3.5 w-3.5" />
              </div>
              <div>
                <h2 className="text-sm font-medium text-white">
                  Enforced Segregation of Duties
                </h2>
                <p className="mt-0.5 text-xs leading-relaxed text-zinc-400">
                  Stateless JWT RBAC and append-only telemetry ledger prevent self-approval of
                  blocked security gates.
                </p>
              </div>
            </div>
          </div>
        </div>

        {/* Right Auth Card */}
        <div className="lg:col-span-6 lg:flex lg:justify-end">
          <div className="w-full max-w-[440px] rounded-2xl border border-zinc-800 bg-zinc-950/95 p-8 shadow-[0_24px_80px_rgba(0,0,0,0.85)] backdrop-blur">
            <div className="flex items-center justify-between">
              <div>
                <h2 className="text-xl font-semibold tracking-tight text-white">
                  {mode === 'login' ? 'Sign in' : 'Create account'}
                </h2>
                <p className="mt-1 text-xs text-zinc-400">
                  {mode === 'login'
                    ? 'Use your Vexor AI workspace account'
                    : 'Register a developer identity to audit pull requests'}
                </p>
              </div>
              <div className="flex h-8 w-8 items-center justify-center rounded-full border border-zinc-800 bg-black text-zinc-300">
                <Lock className="h-3.5 w-3.5" />
              </div>
            </div>

            {/* Segmented Mode Switcher */}
            <div className="mt-6 grid grid-cols-2 rounded-lg border border-zinc-800 bg-black p-1">
              <button
                type="button"
                onClick={() => {
                  setMode('login');
                  setError(null);
                }}
                className={`rounded-md py-1.5 text-xs font-medium transition ${
                  mode === 'login'
                    ? 'bg-white text-black shadow-sm'
                    : 'text-zinc-400 hover:text-white'
                }`}
              >
                Sign in
              </button>
              <button
                type="button"
                onClick={() => {
                  setMode('register');
                  setError(null);
                }}
                className={`rounded-md py-1.5 text-xs font-medium transition ${
                  mode === 'register'
                    ? 'bg-white text-black shadow-sm'
                    : 'text-zinc-400 hover:text-white'
                }`}
              >
                Create account
              </button>
            </div>

            {error && (
              <div
                role="alert"
                className="mt-5 flex items-start gap-2.5 rounded-lg border border-zinc-700 bg-zinc-900 px-3.5 py-2.5 text-xs text-zinc-100"
              >
                <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-white" />
                <span>{error}</span>
              </div>
            )}

            <form onSubmit={handleSubmit} className="mt-6 space-y-4">
              <div>
                <label
                  htmlFor="vexor-email"
                  className="mb-1.5 block text-xs font-medium text-zinc-300"
                >
                  Work email
                </label>
                <input
                  id="vexor-email"
                  type="email"
                  required
                  autoComplete="email"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  placeholder="name@company.com"
                  className="w-full rounded-lg border border-zinc-800 bg-black px-3.5 py-2.5 text-sm text-white placeholder-zinc-600 transition focus:border-white focus:outline-none"
                />
              </div>

              {mode === 'register' && (
                <div>
                  <label
                    htmlFor="vexor-github"
                    className="mb-1.5 block text-xs font-medium text-zinc-300"
                  >
                    GitHub username
                  </label>
                  <input
                    id="vexor-github"
                    type="text"
                    required
                    value={githubUsername}
                    onChange={(e) => setGithubUsername(e.target.value)}
                    placeholder="octocat"
                    className="w-full rounded-lg border border-zinc-800 bg-black px-3.5 py-2.5 text-sm text-white placeholder-zinc-600 transition focus:border-white focus:outline-none"
                  />
                </div>
              )}

              <div>
                <div className="mb-1.5 flex items-center justify-between">
                  <label
                    htmlFor="vexor-password"
                    className="block text-xs font-medium text-zinc-300"
                  >
                    Password
                  </label>
                  {mode === 'register' && (
                    <span className="text-[11px] text-zinc-500">Min. 8 characters</span>
                  )}
                </div>
                <div className="relative">
                  <input
                    id="vexor-password"
                    type={showPassword ? 'text' : 'password'}
                    required
                    minLength={mode === 'register' ? 8 : undefined}
                    autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="Enter your password"
                    className="w-full rounded-lg border border-zinc-800 bg-black py-2.5 pl-3.5 pr-10 text-sm text-white placeholder-zinc-600 transition focus:border-white focus:outline-none"
                  />
                  <button
                    type="button"
                    aria-label={showPassword ? 'Hide password' : 'Show password'}
                    onClick={() => setShowPassword((v) => !v)}
                    className="absolute right-3 top-1/2 -translate-y-1/2 text-zinc-500 hover:text-white transition"
                  >
                    {showPassword ? (
                      <EyeOff className="h-4 w-4" />
                    ) : (
                      <Eye className="h-4 w-4" />
                    )}
                  </button>
                </div>
              </div>

              <button
                type="submit"
                disabled={submitting}
                className="mt-2 inline-flex w-full items-center justify-center gap-2 rounded-lg bg-white px-4 py-2.5 text-sm font-medium text-black transition hover:bg-zinc-200 disabled:cursor-not-allowed disabled:opacity-60"
              >
                <span>
                  {submitting
                    ? mode === 'login'
                      ? 'Signing in...'
                      : 'Creating account...'
                    : mode === 'login'
                    ? 'Continue to Workbench'
                    : 'Create Account'}
                </span>
                <ArrowRight className="h-4 w-4" />
              </button>
            </form>

            {/* Evaluation Personas */}
            <div className="mt-7 border-t border-zinc-800/80 pt-5">
              <div className="mb-2.5 flex items-center justify-between">
                <span className="text-[11px] font-medium uppercase tracking-wider text-zinc-500">
                  Evaluation Accounts
                </span>
                <span className="inline-flex items-center gap-1 text-[11px] text-zinc-500">
                  <CheckCircle2 className="h-3 w-3 text-zinc-400" />
                  1-click fill
                </span>
              </div>
              <div className="grid grid-cols-3 gap-2">
                {DEMO_PERSONAS.map((persona) => {
                  const active = mode === 'login' && email === persona.email;
                  return (
                    <button
                      key={persona.email}
                      type="button"
                      onClick={() => selectPersona(persona.email, persona.password)}
                      className={`rounded-lg border px-2.5 py-2 text-left transition ${
                        active
                          ? 'border-white bg-zinc-900 text-white'
                          : 'border-zinc-800 bg-black text-zinc-400 hover:border-zinc-600 hover:text-zinc-200'
                      }`}
                    >
                      <div className="truncate text-[11px] font-medium">{persona.label}</div>
                      <div className="mt-0.5 truncate font-mono text-[10px] text-zinc-500">
                        {persona.handle}
                      </div>
                    </button>
                  );
                })}
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
