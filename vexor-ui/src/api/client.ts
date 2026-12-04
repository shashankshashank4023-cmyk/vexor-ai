import axios from 'axios';
import type {
  AuthResponse,
  DashboardMetricsView,
  ReviewDetailView,
  ReviewSummaryView,
  TelemetryView,
  UserDto,
} from '../types';
import { mockEngine } from './mockEngine';

export const TOKEN_KEY = 'vexor_v2_token';
export const USER_KEY = 'vexor_v2_user';
export const DEMO_KEY = 'vexor_l7_demo';

const API_BASE =
  import.meta.env.VITE_API_BASE_URL ||
  (typeof window !== 'undefined' && window.location.hostname.endsWith('.vercel.app')
    ? 'https://vexor-ai-production.up.railway.app/api/v1'
    : '/api/v1');

export const http = axios.create({
  baseURL: API_BASE,
  headers: { 'Content-Type': 'application/json' },
});

http.interceptors.request.use((cfg) => {
  const token = localStorage.getItem(TOKEN_KEY);
  if (token) cfg.headers.Authorization = `Bearer ${token}`;
  return cfg;
});

function isBackendOffline(err: unknown): boolean {
  if (!axios.isAxiosError(err)) return false;
  if (!err.response) return true;
  const ct = String(err.response.headers?.['content-type'] ?? '');
  return err.response.status >= 500 && !ct.includes('application/problem+json');
}

function toFriendlyError(err: unknown): Error {
  if (axios.isAxiosError<{ detail?: string; title?: string }>(err)) {
    const msg = err.response?.data?.detail || err.response?.data?.title;
    if (msg) return new Error(msg);
  }
  return err instanceof Error ? err : new Error('Request failed');
}

export const vexorApi = {
  async login(email: string, password: string): Promise<AuthResponse> {
    try {
      const { data } = await http.post<AuthResponse>('/auth/login', { email, password });
      localStorage.removeItem(DEMO_KEY);
      return data;
    } catch (err) {
      if (isBackendOffline(err)) {
        localStorage.setItem(DEMO_KEY, 'true');
        return mockEngine.login(email, password);
      }
      throw toFriendlyError(err);
    }
  },

  async register(email: string, password: string, githubUsername: string): Promise<AuthResponse> {
    try {
      const { data } = await http.post<AuthResponse>('/auth/register', {
        email,
        password,
        githubUsername,
      });
      localStorage.removeItem(DEMO_KEY);
      return data;
    } catch (err) {
      if (isBackendOffline(err)) {
        localStorage.setItem(DEMO_KEY, 'true');
        return mockEngine.register(email, password, githubUsername);
      }
      throw toFriendlyError(err);
    }
  },

  async listReviews(): Promise<ReviewSummaryView[]> {
    if (localStorage.getItem(DEMO_KEY) === 'true') return mockEngine.list();
    try {
      const { data } = await http.get<{ content: ReviewSummaryView[] }>('/reviews');
      return data.content;
    } catch (err) {
      if (isBackendOffline(err)) {
        localStorage.setItem(DEMO_KEY, 'true');
        return mockEngine.list();
      }
      throw err;
    }
  },

  async getReview(id: string): Promise<ReviewDetailView> {
    if (localStorage.getItem(DEMO_KEY) === 'true') return mockEngine.detail(id);
    try {
      const { data } = await http.get<ReviewDetailView>(`/reviews/${id}`);
      return data;
    } catch (err) {
      if (isBackendOffline(err)) {
        localStorage.setItem(DEMO_KEY, 'true');
        return mockEngine.detail(id);
      }
      throw err;
    }
  },

  async submitSandbox(title: string, rawDiff: string, authorHandle: string): Promise<ReviewDetailView> {
    if (localStorage.getItem(DEMO_KEY) === 'true') {
      return mockEngine.submitSandbox(title, rawDiff, authorHandle);
    }
    try {
      const { data } = await http.post<ReviewDetailView>('/reviews/sandbox', { title, rawDiff });
      return data;
    } catch (err) {
      if (isBackendOffline(err)) {
        localStorage.setItem(DEMO_KEY, 'true');
        return mockEngine.submitSandbox(title, rawDiff, authorHandle);
      }
      throw err;
    }
  },

  async simulatePatch(reviewId: string, findingId: string, applied: boolean): Promise<ReviewDetailView> {
    if (localStorage.getItem(DEMO_KEY) === 'true') {
      return mockEngine.simulatePatch(reviewId, findingId, applied);
    }
    try {
      const { data } = await http.patch<ReviewDetailView>(
        `/reviews/${reviewId}/findings/${findingId}/simulate`,
        null,
        { params: { applied } }
      );
      return data;
    } catch (err) {
      if (isBackendOffline(err)) {
        localStorage.setItem(DEMO_KEY, 'true');
        return mockEngine.simulatePatch(reviewId, findingId, applied);
      }
      throw err;
    }
  },

  async getMetrics(): Promise<DashboardMetricsView> {
    if (localStorage.getItem(DEMO_KEY) === 'true') return mockEngine.getMetrics();
    try {
      const { data } = await http.get<DashboardMetricsView>('/reviews/metrics');
      return data;
    } catch (err) {
      if (isBackendOffline(err)) {
        localStorage.setItem(DEMO_KEY, 'true');
        return mockEngine.getMetrics();
      }
      throw err;
    }
  },

  async overrideReview(
    reviewId: string,
    justification: string,
    reviewer: UserDto
  ): Promise<ReviewDetailView> {
    if (localStorage.getItem(DEMO_KEY) === 'true') {
      return mockEngine.overrideReview(reviewId, justification, reviewer);
    }
    try {
      const { data } = await http.patch<ReviewDetailView>(`/reviews/${reviewId}/override`, {
        justification,
      });
      return data;
    } catch (err) {
      if (isBackendOffline(err)) {
        localStorage.setItem(DEMO_KEY, 'true');
        return mockEngine.overrideReview(reviewId, justification, reviewer);
      }
      throw err;
    }
  },

  subscribeReviewTelemetry(
    reviewId: string,
    onEvent: (ev: TelemetryView & { reviewId: string }) => void
  ): () => void {
    if (localStorage.getItem(DEMO_KEY) === 'true') {
      return mockEngine.subscribeReviewSse(reviewId, onEvent);
    }

    const controller = new AbortController();
    const token = localStorage.getItem(TOKEN_KEY);

    void (async () => {
      try {
        const res = await fetch(`${API_BASE}/reviews/${reviewId}/events`, {
          headers: token ? { Authorization: `Bearer ${token}` } : {},
          signal: controller.signal,
        });
        if (!res.ok || !res.body) return;
        const reader = res.body.getReader();
        const decoder = new TextDecoder();
        let buffer = '';
        while (true) {
          const { done, value } = await reader.read();
          if (done) break;
          buffer += decoder.decode(value, { stream: true });
          const frames = buffer.split('\n\n');
          buffer = frames.pop() ?? '';
          for (const frame of frames) {
            const dataLine = frame.split('\n').find((l) => l.startsWith('data:'));
            if (dataLine) {
              const payload = JSON.parse(dataLine.slice(5).trim()) as TelemetryView & { reviewId: string };
              onEvent(payload);
            }
          }
        }
      } catch {
        // Closed via AbortController
      }
    })();

    return () => controller.abort();
  },
};
