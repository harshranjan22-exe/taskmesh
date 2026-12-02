import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  Activity,
  AlertCircle,
  CheckCircle2,
  Clock,
  Layers,
  Plus,
  RefreshCw,
  Server,
} from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { JobStatusBadge, PriorityBadge } from '../components/StatusBadges';
import { SubmitJobModal } from '../components/SubmitJobModal';
import { ErrorBanner, StatCard } from '../components/UiPrimitives';
import { formatDurationMs, formatRelativeTime, shortId } from '../lib/format';
import { loadSettings } from '../lib/settings';
import { useRealtimeEvents } from '../lib/useRealtimeEvents';
import type { DashboardStats, QueueInfo } from '../types/taskmesh';

export function OverviewPage() {
  const navigate = useNavigate();
  const [stats, setStats] = useState<DashboardStats | null>(null);
  const [queues, setQueues] = useState<QueueInfo[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [submitOpen, setSubmitOpen] = useState(false);

  const fetchOverview = useCallback(async () => {
    try {
      const [statsRes, queuesRes] = await Promise.all([
        apiClient.getDashboardStats(),
        apiClient.listQueues(),
      ]);
      setStats(statsRes);
      setQueues(queuesRes);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Unable to reach TaskMesh API.');
    } finally {
      setLoading(false);
    }
  }, []);

  useRealtimeEvents(() => {
    void fetchOverview();
  });

  useEffect(() => {
    void fetchOverview();
    const { autoRefreshMs } = loadSettings();
    if (autoRefreshMs <= 0) return;
    const timer = window.setInterval(() => void fetchOverview(), autoRefreshMs);
    return () => window.clearInterval(timer);
  }, [fetchOverview]);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-slate-900">Overview Dashboard</h1>
          <p className="text-sm text-slate-500">
            Live system metrics from PostgreSQL, RabbitMQ, and registered workers.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => void fetchOverview()}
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

      {error && <ErrorBanner message={error} onRetry={() => void fetchOverview()} />}

      {loading && !stats ? (
        <div className="rounded-lg border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          Loading dashboard metrics...
        </div>
      ) : (
        stats && (
          <>
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
              <StatCard
                label="Total Jobs"
                value={stats.totalJobs}
                subtext={`${stats.processingJobs} currently processing`}
                icon={<Activity className="h-4 w-4" />}
              />
              <StatCard
                label="Completed Jobs"
                value={stats.completedJobs}
                subtext={`${stats.completedLastHour} in the last hour`}
                tone="success"
                icon={<CheckCircle2 className="h-4 w-4" />}
              />
              <StatCard
                label="Failed & Dead"
                value={stats.failedJobs + stats.deadJobs}
                subtext={`${stats.deadJobs} dead · ${stats.failedJobs} failed`}
                tone={stats.deadJobs > 0 ? 'danger' : 'neutral'}
                icon={<AlertCircle className="h-4 w-4" />}
              />
              <StatCard
                label="Pending Jobs"
                value={stats.pendingJobs}
                subtext={`Queue depth: ${stats.totalQueueDepth} · DLQ: ${stats.dlqDepth}`}
                tone="info"
                icon={<Clock className="h-4 w-4" />}
              />
            </div>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
              <StatCard
                label="Active Workers"
                value={`${stats.activeWorkers} / ${stats.totalWorkers}`}
                subtext="Online vs total registered"
                tone={stats.activeWorkers > 0 ? 'success' : 'warning'}
                icon={<Server className="h-4 w-4" />}
              />
              <StatCard
                label="Queue Depth"
                value={stats.totalQueueDepth}
                subtext={`DLQ messages: ${stats.dlqDepth}`}
                icon={<Layers className="h-4 w-4" />}
              />
              <StatCard
                label="Avg Execution Time"
                value={formatDurationMs(stats.averageExecutionTimeMs)}
                subtext="Across recorded attempts"
              />
              <StatCard
                label="Throughput (1h avg)"
                value={`${stats.jobsPerMinute} / min`}
                subtext={`Snapshot: ${formatRelativeTime(stats.generatedAt)}`}
              />
            </div>

            <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
              {/* Queue Summary */}
              <div className="rounded-lg border border-slate-200 bg-white shadow-sm">
                <div className="flex items-center justify-between border-b border-slate-200 px-4 py-3">
                  <h2 className="text-sm font-semibold text-slate-900">Queue Breakdown</h2>
                  <Link to="/queues" className="text-xs font-medium text-slate-600 hover:text-slate-900">
                    View all
                  </Link>
                </div>
                <div className="divide-y divide-slate-100">
                  {queues.map((queue) => (
                    <div key={queue.name} className="flex items-center justify-between px-4 py-3 text-sm">
                      <div>
                        <div className="font-mono text-xs font-medium text-slate-900">{queue.name}</div>
                        <div className="text-xs text-slate-500">
                          {queue.consumerCount} consumers · {queue.available ? 'online' : 'unavailable'}
                        </div>
                      </div>
                      <span
                        className={`rounded-md px-2 py-0.5 font-mono text-xs font-semibold ${
                          queue.deadLetterQueue && queue.messageCount > 0
                            ? 'bg-rose-100 text-rose-800'
                            : 'bg-slate-100 text-slate-800'
                        }`}
                      >
                        {queue.messageCount}
                      </span>
                    </div>
                  ))}
                </div>
              </div>

              {/* Recent Activity */}
              <div className="rounded-lg border border-slate-200 bg-white shadow-sm lg:col-span-2">
                <div className="flex items-center justify-between border-b border-slate-200 px-4 py-3">
                  <h2 className="text-sm font-semibold text-slate-900">Recent Activity</h2>
                  <Link to="/jobs" className="text-xs font-medium text-slate-600 hover:text-slate-900">
                    Explore jobs
                  </Link>
                </div>
                {stats.recentJobs.length === 0 ? (
                  <div className="p-8 text-center text-sm text-slate-500">
                    No jobs submitted yet. Click &ldquo;Submit Job&rdquo; to dispatch your first task.
                  </div>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
                      <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                        <tr>
                          <th className="px-4 py-2.5 font-medium">Job ID</th>
                          <th className="px-4 py-2.5 font-medium">Type</th>
                          <th className="px-4 py-2.5 font-medium">Priority</th>
                          <th className="px-4 py-2.5 font-medium">Status</th>
                          <th className="px-4 py-2.5 font-medium">Attempts</th>
                          <th className="px-4 py-2.5 font-medium">Created</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100">
                        {stats.recentJobs.map((job) => (
                          <tr key={job.id} className="hover:bg-slate-50">
                            <td className="px-4 py-2.5 font-mono text-xs">
                              <Link to={`/jobs/${job.id}`} className="text-slate-900 underline decoration-slate-300 hover:decoration-slate-900">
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
                            <td className="px-4 py-2.5 text-xs text-slate-500">
                              {formatRelativeTime(job.createdAt)}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          </>
        )
      )}

      <SubmitJobModal
        open={submitOpen}
        onClose={() => setSubmitOpen(false)}
        onSubmitted={(job) => navigate(`/jobs/${job.id}`)}
      />
    </div>
  );
}
