import type { JobAttemptStatus, JobPriority, JobStatus, ScheduledJobStatus, WorkerStatus } from '../types/taskmesh';

const JOB_STATUS_STYLES: Record<JobStatus, string> = {
  CREATED: 'bg-slate-100 text-slate-700 border-slate-200',
  QUEUED: 'bg-sky-50 text-sky-700 border-sky-200',
  PROCESSING: 'bg-indigo-50 text-indigo-700 border-indigo-200',
  RETRY_WAIT: 'bg-amber-50 text-amber-700 border-amber-200',
  COMPLETED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  FAILED: 'bg-rose-50 text-rose-700 border-rose-200',
  DEAD: 'bg-red-100 text-red-800 border-red-300',
  CANCELLED: 'bg-zinc-100 text-zinc-600 border-zinc-200',
};

const PRIORITY_STYLES: Record<JobPriority, string> = {
  HIGH: 'bg-rose-50 text-rose-700 border-rose-200',
  MEDIUM: 'bg-slate-100 text-slate-700 border-slate-200',
  LOW: 'bg-zinc-50 text-zinc-600 border-zinc-200',
};

const WORKER_STYLES: Record<WorkerStatus, string> = {
  UP: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  STALE: 'bg-amber-50 text-amber-700 border-amber-200',
  STOPPED: 'bg-zinc-100 text-zinc-600 border-zinc-200',
};

const ATTEMPT_STYLES: Record<JobAttemptStatus, string> = {
  RUNNING: 'bg-indigo-50 text-indigo-700 border-indigo-200',
  SUCCEEDED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  FAILED: 'bg-rose-50 text-rose-700 border-rose-200',
  TIMED_OUT: 'bg-amber-50 text-amber-700 border-amber-200',
};

const SCHEDULED_STYLES: Record<ScheduledJobStatus, string> = {
  SCHEDULED: 'bg-sky-50 text-sky-700 border-sky-200',
  TRIGGERED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  CANCELLED: 'bg-zinc-100 text-zinc-600 border-zinc-200',
};

function Badge({ label, className }: { label: string; className: string }) {
  return (
    <span className={`inline-flex items-center rounded-md border px-2 py-0.5 text-xs font-medium ${className}`}>
      {label}
    </span>
  );
}

export function JobStatusBadge({ status }: { status: JobStatus }) {
  return <Badge label={status} className={JOB_STATUS_STYLES[status]} />;
}

export function PriorityBadge({ priority }: { priority: JobPriority }) {
  return <Badge label={priority} className={PRIORITY_STYLES[priority]} />;
}

export function WorkerStatusBadge({ status }: { status: WorkerStatus }) {
  return <Badge label={status} className={WORKER_STYLES[status]} />;
}

export function AttemptStatusBadge({ status }: { status: JobAttemptStatus }) {
  return <Badge label={status} className={ATTEMPT_STYLES[status]} />;
}

export function ScheduledStatusBadge({ status }: { status: ScheduledJobStatus }) {
  return <Badge label={status} className={SCHEDULED_STYLES[status]} />;
}
