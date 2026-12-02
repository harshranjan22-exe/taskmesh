import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { RefreshCw, RotateCcw } from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { JobStatusBadge, PriorityBadge } from '../components/StatusBadges';
import { ErrorBanner } from '../components/UiPrimitives';
import { formatRelativeTime, shortId } from '../lib/format';
import { loadSettings } from '../lib/settings';
import type { JobSummary, PageResponse } from '../types/taskmesh';

export function FailedJobsPage() {
  const [filterStatus, setFilterStatus] = useState<'DEAD' | 'FAILED'>('DEAD');
  const [jobsPage, setJobsPage] = useState<PageResponse<JobSummary> | null>(null);
  const [loading, setLoading] = useState(true);
  const [retryingId, setRetryingId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const pageSize = loadSettings().defaultPageSize;

  const fetchFailed = useCallback(async () => {
    setLoading(true);
    try {
      const data = await apiClient.listJobs({ status: filterStatus, page: 0, size: pageSize });
      setJobsPage(data);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to load failed jobs.');
    } finally {
      setLoading(false);
    }
  }, [filterStatus, pageSize]);

  useEffect(() => {
    void fetchFailed();
  }, [fetchFailed]);

  async function handleRetry(id: string) {
    setRetryingId(id);
    try {
      await apiClient.retryJob(id);
      await fetchFailed();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Retry request failed.');
    } finally {
      setRetryingId(null);
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-slate-900">Failed & Dead Jobs</h1>
          <p className="text-sm text-slate-500">
            Inspect failure reasons, open execution attempt histories, and trigger manual retries.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <div className="inline-flex rounded-md border border-slate-300 bg-white p-0.5 text-xs font-medium">
            <button
              type="button"
              onClick={() => setFilterStatus('DEAD')}
              className={`rounded px-3 py-1 ${
                filterStatus === 'DEAD' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              DEAD
            </button>
            <button
              type="button"
              onClick={() => setFilterStatus('FAILED')}
              className={`rounded px-3 py-1 ${
                filterStatus === 'FAILED' ? 'bg-slate-900 text-white' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              FAILED
            </button>
          </div>
          <button
            type="button"
            onClick={() => void fetchFailed()}
            className="inline-flex items-center gap-1.5 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            Refresh
          </button>
        </div>
      </div>

      {error && <ErrorBanner message={error} onRetry={() => void fetchFailed()} />}

      <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
        {loading && !jobsPage ? (
          <div className="p-8 text-center text-sm text-slate-500">Loading {filterStatus} jobs...</div>
        ) : jobsPage && jobsPage.content.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-500">
            No jobs currently in <code className="font-mono">{filterStatus}</code> state.
          </div>
        ) : (
          jobsPage && (
            <div className="overflow-x-auto">
              <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
                <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                  <tr>
                    <th className="px-4 py-2.5 font-medium">Job ID</th>
                    <th className="px-4 py-2.5 font-medium">Type</th>
                    <th className="px-4 py-2.5 font-medium">Priority</th>
                    <th className="px-4 py-2.5 font-medium">Status</th>
                    <th className="px-4 py-2.5 font-medium">Attempts</th>
                    <th className="px-4 py-2.5 font-medium">Error Summary</th>
                    <th className="px-4 py-2.5 font-medium">Updated</th>
                    <th className="px-4 py-2.5 font-medium">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {jobsPage.content.map((job) => (
                    <tr key={job.id} className="hover:bg-slate-50">
                      <td className="px-4 py-2.5 font-mono text-xs">
                        <Link to={`/jobs/${job.id}`} className="text-slate-900 underline decoration-slate-300">
                          {shortId(job.id)}
                        </Link>
                      </td>
                      <td className="px-4 py-2.5 text-xs font-medium text-slate-700">{job.type}</td>
                      <td className="px-4 py-2.5">
                        <PriorityBadge priority={job.priority} />
                      </td>
                      <td className="px-4 py-2.5">
                        <JobStatusBadge status={job.status} />
                      </td>
                      <td className="px-4 py-2.5 font-mono text-xs text-slate-600">
                        {job.attemptCount}/{job.maxAttempts}
                      </td>
                      <td className="max-w-md truncate px-4 py-2.5 font-mono text-xs text-rose-700">
                        {job.lastError || '—'}
                      </td>
                      <td className="px-4 py-2.5 text-xs text-slate-500">
                        {formatRelativeTime(job.updatedAt)}
                      </td>
                      <td className="px-4 py-2.5">
                        <button
                          type="button"
                          disabled={retryingId === job.id}
                          onClick={() => void handleRetry(job.id)}
                          className="inline-flex items-center gap-1 rounded bg-slate-900 px-2.5 py-1 text-xs font-medium text-white hover:bg-slate-800 disabled:opacity-50"
                        >
                          <RotateCcw className="h-3 w-3" />
                          {retryingId === job.id ? 'Retrying...' : 'Retry'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )
        )}
      </div>
    </div>
  );
}
