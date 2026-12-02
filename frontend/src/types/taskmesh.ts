export type JobStatus =
  | 'CREATED'
  | 'QUEUED'
  | 'PROCESSING'
  | 'RETRY_WAIT'
  | 'COMPLETED'
  | 'FAILED'
  | 'DEAD'
  | 'CANCELLED';

export type JobPriority = 'LOW' | 'MEDIUM' | 'HIGH';
export type JobType =
  | 'REPORT_GENERATION'
  | 'TEXT_PROCESSING'
  | 'WEBHOOK_DELIVERY'
  | 'PDF_GENERATION'
  | 'EMAIL_NOTIFICATION'
  | 'DATA_CLEANING'
  | 'IMAGE_PROCESSING'
  | 'DOCUMENT_INTELLIGENCE';
export type JobAttemptStatus = 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'TIMED_OUT';
export type WorkerStatus = 'UP' | 'STALE' | 'STOPPED';
export type ScheduledJobStatus = 'SCHEDULED' | 'TRIGGERED' | 'CANCELLED';

export interface JobEvent {
  id: string;
  fromStatus: JobStatus | null;
  toStatus: JobStatus;
  eventType: string;
  message: string | null;
  createdAt: string;
}

export interface JobSummary {
  id: string;
  type: JobType;
  status: JobStatus;
  priority: JobPriority;
  maxAttempts: number;
  attemptCount: number;
  lastError: string | null;
  createdAt: string;
  updatedAt: string;
  completedAt: string | null;
  cancelledAt: string | null;
}

export interface JobDetail {
  id: string;
  type: JobType;
  status: JobStatus;
  priority: JobPriority;
  payload: Record<string, unknown>;
  maxAttempts: number;
  attemptCount: number;
  result: Record<string, unknown> | null;
  lastError: string | null;
  nextRetryAt: string | null;
  deadAt: string | null;
  idempotencyKey: string | null;
  createdAt: string;
  updatedAt: string;
  startedAt: string | null;
  completedAt: string | null;
  cancelledAt: string | null;
  events: JobEvent[];
}

export interface JobAttempt {
  id: string;
  jobId: string;
  attemptNumber: number;
  status: JobAttemptStatus;
  workerId: string | null;
  startedAt: string;
  finishedAt: string | null;
  durationMs: number | null;
  errorCode: string | null;
  errorMessage: string | null;
  output: Record<string, unknown> | null;
}

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

export interface QueueInfo {
  name: string;
  category: string;
  messageCount: number;
  consumerCount: number;
  deadLetterQueue: boolean;
  available: boolean;
}

export interface WorkerInfo {
  id: string;
  hostname: string;
  status: WorkerStatus;
  concurrency: number;
  activeJobs: number;
  processedCount: number;
  failedCount: number;
  lastHeartbeatAt: string;
  startedAt: string;
  stoppedAt: string | null;
  updatedAt: string;
}

export interface DashboardStats {
  totalJobs: number;
  pendingJobs: number;
  processingJobs: number;
  completedJobs: number;
  failedJobs: number;
  deadJobs: number;
  cancelledJobs: number;
  averageExecutionTimeMs: number;
  completedLastHour: number;
  jobsPerMinute: number;
  totalQueueDepth: number;
  dlqDepth: number;
  activeWorkers: number;
  totalWorkers: number;
  recentJobs: JobSummary[];
  generatedAt: string;
}

export interface ScheduledJob {
  id: string;
  type: JobType;
  priority: JobPriority;
  payload: Record<string, unknown>;
  maxAttempts: number;
  scheduledFor: string;
  cronExpression?: string | null;
  runCount?: number;
  lastTriggeredAt?: string | null;
  status: ScheduledJobStatus;
  triggeredJobId: string | null;
  createdAt: string;
  updatedAt: string;
  triggeredAt: string | null;
  cancelledAt: string | null;
}

export interface ApiErrorPayload {
  timestamp?: string;
  status: number;
  error: string;
  message: string;
  path?: string;
  fieldErrors?: Record<string, string>;
}

export interface CreateJobInput {
  type: JobType;
  priority: JobPriority;
  payload: Record<string, unknown>;
  maxAttempts: number;
  idempotencyKey?: string;
}

export interface CreateScheduledJobInput {
  type: JobType;
  priority: JobPriority;
  payload: Record<string, unknown>;
  maxAttempts: number;
  scheduledFor?: string;
  cronExpression?: string;
}

export type UserRole = 'USER' | 'ADMIN';

export interface UserProfile {
  id: string;
  email: string;
  name: string;
  role: UserRole;
  enabled: boolean;
  createdAt: string;
}

export interface AuthResponse {
  accessToken: string;
  tokenType: string;
  expiresInSeconds: number;
  user: UserProfile;
}

export interface ApiKeyInfo {
  id: string;
  name: string;
  keyPrefix: string;
  revoked: boolean;
  createdAt: string;
  lastUsedAt: string | null;
  revokedAt: string | null;
}

export interface CreateApiKeyResponse {
  apiKey: ApiKeyInfo;
  rawKey: string;
}

export type WorkflowStatus = 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';

export interface WorkflowStepInput {
  name?: string;
  type: JobType;
  priority?: JobPriority;
  payload: Record<string, unknown>;
  passPreviousOutput?: boolean;
}

export interface CreateWorkflowInput {
  name: string;
  steps: WorkflowStepInput[];
}

export interface WorkflowDetail {
  id: string;
  name: string;
  status: WorkflowStatus;
  totalSteps: number;
  currentStepIndex: number;
  steps: Array<Record<string, unknown>>;
  sharedContext: Record<string, unknown>;
  errorMessage: string | null;
  createdAt: string;
  updatedAt: string;
  completedAt: string | null;
  stepJobs: JobSummary[];
}

export interface RealtimeUpdateEvent {
  kind: 'JOB' | 'WORKFLOW';
  id: string;
  workflowId: string | null;
  userId: string | null;
  type: string | null;
  status: string | null;
  message: string | null;
  timestamp: string;
}
