import { clearAuthSession, loadAuthToken } from '../lib/auth';
import { loadSettings } from '../lib/settings';
import type {
  ApiErrorPayload,
  ApiKeyInfo,
  AuthResponse,
  CreateApiKeyResponse,
  CreateJobInput,
  CreateScheduledJobInput,
  CreateWorkflowInput,
  DashboardStats,
  JobAttempt,
  JobDetail,
  JobPriority,
  JobStatus,
  JobSummary,
  JobType,
  PageResponse,
  QueueInfo,
  ScheduledJob,
  ScheduledJobStatus,
  UserProfile,
  WorkflowDetail,
  WorkerInfo,
} from '../types/taskmesh';

export class ApiClientError extends Error {
  readonly status: number;
  readonly fieldErrors?: Record<string, string>;

  constructor(status: number, message: string, fieldErrors?: Record<string, string>) {
    super(message);
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

function buildAuthHeaders(skipAuth = false): Record<string, string> {
  if (skipAuth) return {};
  const token = loadAuthToken();
  return token ? { Authorization: `Bearer ${token}` } : {};
}

async function parseError(response: Response): Promise<ApiClientError> {
  let message = `Request failed (${response.status})`;
  let fieldErrors: Record<string, string> | undefined;
  try {
    const payload = (await response.json()) as ApiErrorPayload;
    if (payload.message) message = payload.message;
    fieldErrors = payload.fieldErrors;
  } catch {
    // keep default status message
  }
  return new ApiClientError(response.status, message, fieldErrors);
}

async function request<T>(path: string, init?: RequestInit, options?: { skipAuth?: boolean }): Promise<T> {
  const { apiBaseUrl } = loadSettings();
  const url = `${apiBaseUrl}${path}`;

  const response = await fetch(url, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...buildAuthHeaders(options?.skipAuth),
      ...(init?.headers ?? {}),
    },
  });

  if (response.status === 401 && !options?.skipAuth) {
    clearAuthSession();
    if (window.location.pathname !== '/login') {
      window.location.assign('/login');
    }
  }

  if (!response.ok) {
    throw await parseError(response);
  }

  return (await response.json()) as T;
}

export const apiClient = {
  register(input: { email: string; name: string; password: string }): Promise<AuthResponse> {
    return request<AuthResponse>(
      '/api/v1/auth/register',
      { method: 'POST', body: JSON.stringify(input) },
      { skipAuth: true }
    );
  },

  login(input: { email: string; password: string }): Promise<AuthResponse> {
    return request<AuthResponse>(
      '/api/v1/auth/login',
      { method: 'POST', body: JSON.stringify(input) },
      { skipAuth: true }
    );
  },

  me(): Promise<UserProfile> {
    return request<UserProfile>('/api/v1/auth/me');
  },

  listApiKeys(): Promise<ApiKeyInfo[]> {
    return request<ApiKeyInfo[]>('/api/v1/api-keys');
  },

  createApiKey(name: string): Promise<CreateApiKeyResponse> {
    return request<CreateApiKeyResponse>('/api/v1/api-keys', {
      method: 'POST',
      body: JSON.stringify({ name }),
    });
  },

  revokeApiKey(id: string): Promise<ApiKeyInfo> {
    return request<ApiKeyInfo>(`/api/v1/api-keys/${encodeURIComponent(id)}/revoke`, {
      method: 'POST',
    });
  },

  getDashboardStats(): Promise<DashboardStats> {
    return request<DashboardStats>('/api/v1/dashboard/stats');
  },

  listJobs(params: {
    status?: JobStatus | '';
    priority?: JobPriority | '';
    type?: JobType | '';
    search?: string;
    page?: number;
    size?: number;
  }): Promise<PageResponse<JobSummary>> {
    const query = new URLSearchParams();
    if (params.status) query.set('status', params.status);
    if (params.priority) query.set('priority', params.priority);
    if (params.type) query.set('type', params.type);
    if (params.search && params.search.trim()) query.set('search', params.search.trim());
    query.set('page', String(params.page ?? 0));
    query.set('size', String(params.size ?? 20));
    return request<PageResponse<JobSummary>>(`/api/v1/jobs?${query.toString()}`);
  },

  getJob(id: string): Promise<JobDetail> {
    return request<JobDetail>(`/api/v1/jobs/${encodeURIComponent(id)}`);
  },

  getJobAttempts(id: string): Promise<JobAttempt[]> {
    return request<JobAttempt[]>(`/api/v1/jobs/${encodeURIComponent(id)}/attempts`);
  },

  async createJob(input: CreateJobInput): Promise<{ job: JobDetail; replay: boolean }> {
    const { apiBaseUrl } = loadSettings();
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      ...buildAuthHeaders(false),
    };
    if (input.idempotencyKey && input.idempotencyKey.trim()) {
      headers['Idempotency-Key'] = input.idempotencyKey.trim();
    }
    const res = await fetch(`${apiBaseUrl}/api/v1/jobs`, {
      method: 'POST',
      headers,
      body: JSON.stringify({
        type: input.type,
        priority: input.priority,
        payload: input.payload,
        maxAttempts: input.maxAttempts,
      }),
    });

    if (res.status === 401) {
      clearAuthSession();
      if (window.location.pathname !== '/login') {
        window.location.assign('/login');
      }
    }

    if (!res.ok) {
      throw await parseError(res);
    }

    const job = (await res.json()) as JobDetail;
    const replay = res.headers.get('X-Idempotency-Replay') === 'true';
    return { job, replay };
  },

  retryJob(id: string): Promise<JobDetail> {
    return request<JobDetail>(`/api/v1/jobs/${encodeURIComponent(id)}/retry`, { method: 'POST' });
  },

  cancelJob(id: string): Promise<JobDetail> {
    return request<JobDetail>(`/api/v1/jobs/${encodeURIComponent(id)}/cancel`, { method: 'POST' });
  },

  async downloadJobArtifact(id: string, fallbackName: string): Promise<void> {
    const { apiBaseUrl } = loadSettings();
    const res = await fetch(`${apiBaseUrl}/api/v1/jobs/${encodeURIComponent(id)}/artifact`, {
      headers: buildAuthHeaders(false),
    });
    if (!res.ok) {
      throw await parseError(res);
    }
    const blob = await res.blob();
    const disposition = res.headers.get('Content-Disposition') ?? '';
    const match = /filename="?([^";]+)"?/i.exec(disposition);
    const filename = match?.[1] || fallbackName;
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.setAttribute('download', filename);
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  },

  listQueues(): Promise<QueueInfo[]> {
    return request<QueueInfo[]>('/api/v1/queues');
  },

  listWorkers(): Promise<WorkerInfo[]> {
    return request<WorkerInfo[]>('/api/v1/workers');
  },

  getWorker(id: string): Promise<WorkerInfo> {
    return request<WorkerInfo>(`/api/v1/workers/${encodeURIComponent(id)}`);
  },

  listScheduledJobs(params: { status?: ScheduledJobStatus | ''; page?: number; size?: number }): Promise<PageResponse<ScheduledJob>> {
    const query = new URLSearchParams();
    if (params.status) query.set('status', params.status);
    query.set('page', String(params.page ?? 0));
    query.set('size', String(params.size ?? 20));
    return request<PageResponse<ScheduledJob>>(`/api/v1/scheduled-jobs?${query.toString()}`);
  },

  createScheduledJob(input: CreateScheduledJobInput): Promise<ScheduledJob> {
    return request<ScheduledJob>('/api/v1/scheduled-jobs', {
      method: 'POST',
      body: JSON.stringify(input),
    });
  },

  cancelScheduledJob(id: string): Promise<ScheduledJob> {
    return request<ScheduledJob>(`/api/v1/scheduled-jobs/${encodeURIComponent(id)}/cancel`, {
      method: 'POST',
    });
  },

  createWorkflow(input: CreateWorkflowInput): Promise<WorkflowDetail> {
    return request<WorkflowDetail>('/api/v1/workflows', {
      method: 'POST',
      body: JSON.stringify(input),
    });
  },

  listWorkflows(page = 0, size = 10): Promise<PageResponse<WorkflowDetail>> {
    return request<PageResponse<WorkflowDetail>>(`/api/v1/workflows?page=${page}&size=${size}`);
  },

  getWorkflow(id: string): Promise<WorkflowDetail> {
    return request<WorkflowDetail>(`/api/v1/workflows/${encodeURIComponent(id)}`);
  },

  checkHealth(): Promise<{ status: string }> {
    return request<{ status: string }>('/actuator/health', undefined, { skipAuth: true });
  },
};
