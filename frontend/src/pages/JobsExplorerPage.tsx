import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ChevronLeft, ChevronRight, Plus, RefreshCw, Search } from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { JobStatusBadge, PriorityBadge, ScheduledStatusBadge } from '../components/StatusBadges';
import { SubmitJobModal } from '../components/SubmitJobModal';
import { ErrorBanner } from '../components/UiPrimitives';
import { formatDateTime, formatRelativeTime, shortId } from '../lib/format';
import { loadSettings } from '../lib/settings';
import type {
  JobPriority,
  JobStatus,
  JobSummary,
  JobType,
  PageResponse,
  ScheduledJob,
  ScheduledJobStatus,
} from '../types/taskmesh';

const ALL_STATUSES: JobStatus[] = [
  'CREATED',
  'QUEUED',
  'PROCESSING',
  'RETRY_WAIT',
  'COMPLETED',
  'FAILED',
  'DEAD',
  'CANCELLED',
];

export function JobsExplorerPage() {
  const navigate = useNavigate();
  const [tab, setTab] = useState<'jobs' | 'scheduled'>('jobs');

  // Jobs filter state
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState<JobStatus | ''>('');
  const [priority, setPriority] = useState<JobPriority | ''>('');
  const [type, setType] = useState<JobType | ''>('');
  const [page, setPage] = useState(0);
  const [jobsPage, setJobsPage] = useState<PageResponse<JobSummary> | null>(null);

  // Scheduled jobs state
  const [scheduledStatus, setScheduledStatus] = useState<ScheduledJobStatus | ''>('');
  const [scheduledPage, setScheduledPage] = useState(0);
  const [scheduledData, setScheduledData] = useState<PageResponse<ScheduledJob> | null>(null);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [submitOpen, setSubmitOpen] = useState(false);

  const pageSize = loadSettings().defaultPageSize;

  const fetchJobs = useCallback(async () => {
    setLoading(true);
    try {
      const data = await apiClient.listJobs({
        status,
        priority,
        type,
        search,
        page,
        size: pageSize,
      });
      setJobsPage(data);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to load jobs.');
    } finally {
      setLoading(false);
    }
  }, [status, priority, type, search, page, pageSize]);

  const fetchScheduled = useCallback(async () => {
    setLoading(true);
    try {
      const data = await apiClient.listScheduledJobs({
        status: scheduledStatus,
        page: scheduledPage,
        size: pageSize,
      });
      setScheduledData(data);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to load scheduled jobs.');
    } finally {
      setLoading(false);
    }
  }, [scheduledStatus, scheduledPage, pageSize]);

  useEffect(() => {
    if (tab === 'jobs') {
      void fetchJobs();
    } else {
      void fetchScheduled();
    }
  }, [tab, fetchJobs, fetchScheduled]);

  async function handleCancelScheduled(id: string) {
    try {
      await apiClient.cancelScheduledJob(id);
      await fetchScheduled();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to cancel scheduled job.');
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-slate-900">Jobs Explorer</h1>
          <p className="text-sm text-slate-500">
            Search, filter, paginate, and inspect immediate or scheduled jobs.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => (tab === 'jobs' ? void fetchJobs() : void fetchScheduled())}
            className="inline-flex items-center gap-1.5 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            Refresh
          </button>
          <button
            type="button"
            onClick={() => setSubmitOpen(true)}
            className="inline-flex items-center gap-1.5 rounded-md bg-slate-900 px-3.5 py-1.5 text-sm font-medium text-white hover:bg-slate-800"
          >
            <Plus className="h-4 w-4" />
            Submit Job
          </button>
        </div>
      </div>

      {/* Tabs */}
      <div className="border-b border-slate-200">
        <div className="flex gap-6">
          <button
            type="button"
            onClick={() => setTab('jobs')}
            className={`border-b-2 pb-2.5 text-sm font-medium ${
              tab === 'jobs'
                ? 'border-slate-900 text-slate-900'
                : 'border-transparent text-slate-500 hover:text-slate-700'
            }`}
          >
            All Jobs
          </button>
          <button
            type="button"
            onClick={() => setTab('scheduled')}
            className={`border-b-2 pb-2.5 text-sm font-medium ${
              tab === 'scheduled'
                ? 'border-slate-900 text-slate-900'
                : 'border-transparent text-slate-500 hover:text-slate-700'
            }`}
          >
            Scheduled Jobs
          </button>
        </div>
      </div>

      {error && (
        <ErrorBanner
          message={error}
          onRetry={() => (tab === 'jobs' ? void fetchJobs() : void fetchScheduled())}
        />
      )}

      {tab === 'jobs' ? (
        <>
          <div className="grid grid-cols-1 gap-3 rounded-lg border border-slate-200 bg-white p-3.5 shadow-sm sm:grid-cols-2 lg:grid-cols-4">
            <div className="relative">
              <Search className="pointer-events-none absolute left-2.5 top-2.5 h-4 w-4 text-slate-400" />
              <input
                type="text"
                placeholder="Search ID, error, or key..."
                value={search}
                onChange={(e) => {
                  setSearch(e.target.value);
                  setPage(0);
                }}
                className="w-full rounded-md border border-slate-300 py-1.5 pl-8 pr-3 text-sm focus:border-slate-900 focus:outline-none"
              />
            </div>

            <select
              value={status}
              onChange={(e) => {
                setStatus(e.target.value as JobStatus | '');
                setPage(0);
              }}
              className="rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
            >
              <option value="">All Statuses</option>
              {ALL_STATUSES.map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>

            <select
              value={priority}
              onChange={(e) => {
                setPriority(e.target.value as JobPriority | '');
                setPage(0);
              }}
              className="rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
            >
              <option value="">All Priorities</option>
              <option value="HIGH">HIGH</option>
              <option value="MEDIUM">MEDIUM</option>
              <option value="LOW">LOW</option>
            </select>

            <select
              value={type}
              onChange={(e) => {
                setType(e.target.value as JobType | '');
                setPage(0);
              }}
              className="rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
            >
              <option value="">All Types</option>
              <option value="REPORT_GENERATION">REPORT_GENERATION</option>
              <option value="DOCUMENT_INTELLIGENCE">DOCUMENT_INTELLIGENCE</option>
              <option value="PDF_GENERATION">PDF_GENERATION</option>
              <option value="DATA_CLEANING">DATA_CLEANING</option>
              <option value="EMAIL_NOTIFICATION">EMAIL_NOTIFICATION</option>
              <option value="IMAGE_PROCESSING">IMAGE_PROCESSING</option>
              <option value="WEBHOOK_DELIVERY">WEBHOOK_DELIVERY</option>
              <option value="TEXT_PROCESSING">TEXT_PROCESSING</option>
            </select>
          </div>

          <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
            {loading && !jobsPage ? (
              <div className="p-8 text-center text-sm text-slate-500">Loading jobs...</div>
            ) : jobsPage && jobsPage.content.length === 0 ? (
              <div className="p-8 text-center text-sm text-slate-500">
                No jobs match the current filters.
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
                        <th className="px-4 py-2.5 font-medium">Last Error</th>
                        <th className="px-4 py-2.5 font-medium">Created</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {jobsPage.content.map((job) => (
                        <tr key={job.id} className="hover:bg-slate-50">
                          <td className="px-4 py-2.5 font-mono text-xs">
                            <Link
                              to={`/jobs/${job.id}`}
                              className="font-medium text-slate-900 underline decoration-slate-300 hover:decoration-slate-900"
                            >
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
                          <td className="max-w-xs truncate px-4 py-2.5 text-xs text-rose-700">
                            {job.lastError || <span className="text-slate-400">—</span>}
                          </td>
                          <td className="px-4 py-2.5 text-xs text-slate-500">
                            {formatRelativeTime(job.createdAt)}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )
            )}

            {jobsPage && (
              <div className="flex items-center justify-between border-t border-slate-200 bg-slate-50 px-4 py-2.5 text-xs text-slate-600">
                <span>
                  Showing page {jobsPage.page + 1} of {Math.max(1, jobsPage.totalPages)} ({jobsPage.totalElements} total)
                </span>
                <div className="flex items-center gap-1.5">
                  <button
                    type="button"
                    disabled={jobsPage.first}
                    onClick={() => setPage((p) => Math.max(0, p - 1))}
                    className="inline-flex items-center gap-1 rounded border border-slate-300 bg-white px-2.5 py-1 font-medium hover:bg-slate-100 disabled:opacity-40"
                  >
                    <ChevronLeft className="h-3.5 w-3.5" />
                    Prev
                  </button>
                  <button
                    type="button"
                    disabled={jobsPage.last}
                    onClick={() => setPage((p) => p + 1)}
                    className="inline-flex items-center gap-1 rounded border border-slate-300 bg-white px-2.5 py-1 font-medium hover:bg-slate-100 disabled:opacity-40"
                  >
                    Next
                    <ChevronRight className="h-3.5 w-3.5" />
                  </button>
                </div>
              </div>
            )}
          </div>
        </>
      ) : (
        <div className="space-y-3">
          <div className="flex items-center gap-3 rounded-lg border border-slate-200 bg-white p-3.5 shadow-sm">
            <select
              value={scheduledStatus}
              onChange={(e) => {
                setScheduledStatus(e.target.value as ScheduledJobStatus | '');
                setScheduledPage(0);
              }}
              className="rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
            >
              <option value="">All Scheduled Statuses</option>
              <option value="SCHEDULED">SCHEDULED</option>
              <option value="TRIGGERED">TRIGGERED</option>
              <option value="CANCELLED">CANCELLED</option>
            </select>
          </div>

          <div className="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
            {scheduledData && scheduledData.content.length === 0 ? (
              <div className="p-8 text-center text-sm text-slate-500">No scheduled jobs found.</div>
            ) : (
              scheduledData && (
                <div className="overflow-x-auto">
                  <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
                    <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                      <tr>
                        <th className="px-4 py-2.5 font-medium">Schedule ID</th>
                        <th className="px-4 py-2.5 font-medium">Type</th>
                        <th className="px-4 py-2.5 font-medium">Priority</th>
                        <th className="px-4 py-2.5 font-medium">Status</th>
                        <th className="px-4 py-2.5 font-medium">Cron / Runs</th>
                        <th className="px-4 py-2.5 font-medium">Next Run</th>
                        <th className="px-4 py-2.5 font-medium">Latest Job</th>
                        <th className="px-4 py-2.5 font-medium">Action</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {scheduledData.content.map((item) => (
                        <tr key={item.id} className="hover:bg-slate-50">
                          <td className="px-4 py-2.5 font-mono text-xs text-slate-700">{shortId(item.id)}</td>
                          <td className="px-4 py-2.5 text-xs font-medium text-slate-700">{item.type}</td>
                          <td className="px-4 py-2.5">
                            <PriorityBadge priority={item.priority} />
                          </td>
                          <td className="px-4 py-2.5">
                            <ScheduledStatusBadge status={item.status} />
                          </td>
                          <td className="px-4 py-2.5 text-xs text-slate-600">
                            {item.cronExpression ? (
                              <span className="inline-flex items-center gap-1 rounded bg-slate-100 px-2 py-0.5 font-mono text-[11px] text-slate-800">
                                {item.cronExpression} ({item.runCount ?? 0} runs)
                              </span>
                            ) : (
                              <span className="text-slate-400">One-time</span>
                            )}
                          </td>
                          <td className="px-4 py-2.5 text-xs text-slate-600">{formatDateTime(item.scheduledFor)}</td>
                          <td className="px-4 py-2.5 font-mono text-xs">
                            {item.triggeredJobId ? (
                              <Link
                                to={`/jobs/${item.triggeredJobId}`}
                                className="text-slate-900 underline decoration-slate-300"
                              >
                                {shortId(item.triggeredJobId)}
                              </Link>
                            ) : (
                              '—'
                            )}
                          </td>
                          <td className="px-4 py-2.5">
                            {item.status === 'SCHEDULED' && (
                              <button
                                type="button"
                                onClick={() => void handleCancelScheduled(item.id)}
                                className="rounded border border-rose-300 bg-rose-50 px-2 py-1 text-xs font-medium text-rose-700 hover:bg-rose-100"
                              >
                                Cancel
                              </button>
                            )}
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
      )}

      <SubmitJobModal
        open={submitOpen}
        onClose={() => setSubmitOpen(false)}
        onSubmitted={(job) => navigate(`/jobs/${job.id}`)}
      />
    </div>
  );
}
