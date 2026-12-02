import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, Ban, Download, RefreshCw, RotateCcw } from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { AttemptStatusBadge, JobStatusBadge, PriorityBadge } from '../components/StatusBadges';
import { ErrorBanner, JsonPanel } from '../components/UiPrimitives';
import { formatDateTime, formatDurationMs } from '../lib/format';
import type { JobAttempt, JobDetail } from '../types/taskmesh';

export function JobDetailsPage() {
  const { id } = useParams<{ id: string }>();
  const [job, setJob] = useState<JobDetail | null>(null);
  const [attempts, setAttempts] = useState<JobAttempt[]>([]);
  const [loading, setLoading] = useState(true);
  const [actionBusy, setActionBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const loadJob = useCallback(async () => {
    if (!id) return;
    try {
      const [jobRes, attemptsRes] = await Promise.all([
        apiClient.getJob(id),
        apiClient.getJobAttempts(id),
      ]);
      setJob(jobRes);
      setAttempts(attemptsRes);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to load job details.');
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    void loadJob();
  }, [loadJob]);

  async function handleRetry() {
    if (!id) return;
    setActionBusy(true);
    try {
      await apiClient.retryJob(id);
      await loadJob();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to retry job.');
    } finally {
      setActionBusy(false);
    }
  }

  async function handleCancel() {
    if (!id) return;
    setActionBusy(true);
    try {
      await apiClient.cancelJob(id);
      await loadJob();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to cancel job.');
    } finally {
      setActionBusy(false);
    }
  }

  const canRetry = job && (job.status === 'FAILED' || job.status === 'DEAD');
  const hasArtifact =
    job &&
    job.status === 'COMPLETED' &&
    Boolean(
      job.result?.pdfBase64 ||
        job.result?.outputBase64 ||
        job.result?.csvContent ||
        job.result?.transformedText
    );

  async function handleDownloadArtifact() {
    if (!job || !id) return;
    setActionBusy(true);
    try {
      const ext = job.result?.pdfBase64
        ? 'pdf'
        : job.result?.outputBase64
          ? (String(job.result?.outputFormat ?? 'png').toLowerCase() === 'jpeg' ? 'jpg' : 'png')
          : job.result?.csvContent
            ? 'csv'
            : 'txt';
      await apiClient.downloadJobArtifact(id, `taskmesh-${id}.${ext}`);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to download artifact.');
    } finally {
      setActionBusy(false);
    }
  }
  const canCancel =
    job &&
    (job.status === 'CREATED' ||
      job.status === 'QUEUED' ||
      job.status === 'RETRY_WAIT' ||
      job.status === 'FAILED');

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-1">
          <Link to="/jobs" className="inline-flex items-center gap-1 text-xs font-medium text-slate-500 hover:text-slate-900">
            <ArrowLeft className="h-3.5 w-3.5" />
            Back to Jobs Explorer
          </Link>
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="font-mono text-lg font-semibold text-slate-900">{id}</h1>
            {job && <JobStatusBadge status={job.status} />}
            {job && <PriorityBadge priority={job.priority} />}
          </div>
        </div>

        <div className="flex items-center gap-2">
          {hasArtifact && (
            <button
              type="button"
              disabled={actionBusy}
              onClick={() => void handleDownloadArtifact()}
              className="inline-flex items-center gap-1.5 rounded-md bg-emerald-600 px-3 py-1.5 text-sm font-medium text-white hover:bg-emerald-700 disabled:opacity-50"
            >
              <Download className="h-3.5 w-3.5" />
              Download Artifact
            </button>
          )}
          <button
            type="button"
            onClick={() => void loadJob()}
            className="inline-flex items-center gap-1.5 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            Refresh
          </button>
          {canRetry && (
            <button
              type="button"
              disabled={actionBusy}
              onClick={() => void handleRetry()}
              className="inline-flex items-center gap-1.5 rounded-md bg-slate-900 px-3 py-1.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
            >
              <RotateCcw className="h-3.5 w-3.5" />
              Retry Job
            </button>
          )}
          {canCancel && (
            <button
              type="button"
              disabled={actionBusy}
              onClick={() => void handleCancel()}
              className="inline-flex items-center gap-1.5 rounded-md border border-rose-300 bg-rose-50 px-3 py-1.5 text-sm font-medium text-rose-700 hover:bg-rose-100 disabled:opacity-50"
            >
              <Ban className="h-3.5 w-3.5" />
              Cancel
            </button>
          )}
        </div>
      </div>

      {error && <ErrorBanner message={error} onRetry={() => void loadJob()} />}

      {loading && !job ? (
        <div className="rounded-lg border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          Loading job details...
        </div>
      ) : (
        job && (
          <>
            {job.lastError && (
              <div className="rounded-lg border border-rose-200 bg-rose-50 p-4 text-sm text-rose-800">
                <div className="font-semibold">Last Recorded Error</div>
                <div className="mt-1 font-mono text-xs">{job.lastError}</div>
              </div>
            )}

            {/* Metadata Grid */}
            <div className="grid grid-cols-2 gap-4 rounded-lg border border-slate-200 bg-white p-4 shadow-sm sm:grid-cols-4">
              <div>
                <div className="text-xs text-slate-500">Type</div>
                <div className="mt-0.5 text-sm font-medium text-slate-900">{job.type}</div>
              </div>
              <div>
                <div className="text-xs text-slate-500">Attempts</div>
                <div className="mt-0.5 font-mono text-sm text-slate-900">
                  {job.attemptCount} / {job.maxAttempts}
                </div>
              </div>
              <div>
                <div className="text-xs text-slate-500">Idempotency Key</div>
                <div className="mt-0.5 truncate font-mono text-xs text-slate-700">
                  {job.idempotencyKey || '—'}
                </div>
              </div>
              <div>
                <div className="text-xs text-slate-500">Next Retry At</div>
                <div className="mt-0.5 text-xs text-slate-700">{formatDateTime(job.nextRetryAt)}</div>
              </div>
              <div>
                <div className="text-xs text-slate-500">Created At</div>
                <div className="mt-0.5 text-xs text-slate-700">{formatDateTime(job.createdAt)}</div>
              </div>
              <div>
                <div className="text-xs text-slate-500">Started At</div>
                <div className="mt-0.5 text-xs text-slate-700">{formatDateTime(job.startedAt)}</div>
              </div>
              <div>
                <div className="text-xs text-slate-500">Completed At</div>
                <div className="mt-0.5 text-xs text-slate-700">{formatDateTime(job.completedAt)}</div>
              </div>
              <div>
                <div className="text-xs text-slate-500">Dead / Cancelled At</div>
                <div className="mt-0.5 text-xs text-slate-700">
                  {formatDateTime(job.deadAt || job.cancelledAt)}
                </div>
              </div>
            </div>

            {job.status === 'COMPLETED' && typeof job.result?.outputBase64 === 'string' && (
              <div className="rounded-lg border border-slate-200 bg-white p-4 shadow-sm">
                <div className="mb-2 text-sm font-semibold text-slate-900">Processed Image Preview</div>
                <img
                  src={`data:${String(job.result.contentType ?? 'image/png')};base64,${job.result.outputBase64}`}
                  alt="Processed output"
                  className="max-h-72 rounded border border-slate-200"
                />
              </div>
            )}

            <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
              <JsonPanel title="Job Payload" data={job.payload} />
              <JsonPanel title="Execution Result" data={job.result} />
            </div>

            {/* Attempts */}
            <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
              <div className="border-b border-slate-200 px-4 py-3 text-sm font-semibold text-slate-900">
                Execution Attempts ({attempts.length})
              </div>
              {attempts.length === 0 ? (
                <div className="p-6 text-center text-sm text-slate-500">No execution attempts recorded yet.</div>
              ) : (
                <div className="overflow-x-auto">
                  <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
                    <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                      <tr>
                        <th className="px-4 py-2.5 font-medium">#</th>
                        <th className="px-4 py-2.5 font-medium">Status</th>
                        <th className="px-4 py-2.5 font-medium">Worker ID</th>
                        <th className="px-4 py-2.5 font-medium">Duration</th>
                        <th className="px-4 py-2.5 font-medium">Started At</th>
                        <th className="px-4 py-2.5 font-medium">Error</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {attempts.map((att) => (
                        <tr key={att.id}>
                          <td className="px-4 py-2.5 font-mono text-xs">{att.attemptNumber}</td>
                          <td className="px-4 py-2.5">
                            <AttemptStatusBadge status={att.status} />
                          </td>
                          <td className="px-4 py-2.5 font-mono text-xs text-slate-700">{att.workerId || '—'}</td>
                          <td className="px-4 py-2.5 font-mono text-xs text-slate-600">
                            {formatDurationMs(att.durationMs)}
                          </td>
                          <td className="px-4 py-2.5 text-xs text-slate-500">{formatDateTime(att.startedAt)}</td>
                          <td className="max-w-sm truncate px-4 py-2.5 font-mono text-xs text-rose-700">
                            {att.errorMessage ? `${att.errorCode}: ${att.errorMessage}` : '—'}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>

            {/* State Transition History */}
            <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
              <div className="border-b border-slate-200 px-4 py-3 text-sm font-semibold text-slate-900">
                Lifecycle Event History ({job.events.length})
              </div>
              <div className="divide-y divide-slate-100">
                {job.events.map((ev) => (
                  <div key={ev.id} className="flex flex-wrap items-center justify-between gap-2 px-4 py-3 text-xs">
                    <div className="flex items-center gap-2">
                      <span className="rounded bg-slate-100 px-2 py-0.5 font-mono font-medium text-slate-800">
                        {ev.eventType}
                      </span>
                      <span className="font-mono text-slate-500">
                        {ev.fromStatus ?? 'INIT'} &rarr; {ev.toStatus}
                      </span>
                      {ev.message && <span className="text-slate-700">{ev.message}</span>}
                    </div>
                    <span className="text-slate-400">{formatDateTime(ev.createdAt)}</span>
                  </div>
                ))}
              </div>
            </div>
          </>
        )
      )}
    </div>
  );
}
