import { useCallback, useEffect, useState, type ChangeEvent, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import {
  Bell,
  Brain,
  CheckCircle2,
  Clock,
  Copy,
  Download,
  ExternalLink,
  FileSpreadsheet,
  FileText,
  Filter,
  GitBranch,
  Image as ImageIcon,
  Mail,
  Play,
  Sparkles,
  Upload,
  Zap,
} from 'lucide-react';
import { apiClient, ApiClientError } from '../api/client';
import { JobStatusBadge, PriorityBadge } from '../components/StatusBadges';
import {
  CommsStudioPanel,
  DataCleanerPanel,
  ImageStudioPanel,
  PdfInvoicePanel,
} from '../components/studio/StudioWorkflowPanels';
import {
  DocumentAiPanel,
  WorkflowPipelinePanel,
} from '../components/studio/PipelineAndDocPanels';
import { ErrorBanner } from '../components/UiPrimitives';
import { useRealtimeEvents } from '../lib/useRealtimeEvents';
import { downloadCsvFile, parseCsvRowsForPreview } from '../lib/csv';
import { formatDateTime, formatRelativeTime, shortId } from '../lib/format';
import type { JobDetail, JobPriority, JobSummary } from '../types/taskmesh';

const SAMPLE_SALES_CSV = `date,region,category,units,amount
2026-12-01,North,Cloud Compute,14,1420.50
2026-12-01,South,Enterprise SaaS,8,2150.00
2026-12-01,West,Managed Storage,22,890.25
2026-12-02,North,Enterprise SaaS,11,3100.00
2026-12-02,East,Cloud Compute,9,945.00
2026-12-02,South,Support Plan,5,650.00
2026-12-02,West,Cloud Compute,17,1780.75`;

const SAMPLE_COSTS_JSON = JSON.stringify(
  [
    { service: 'PostgreSQL Primary', env: 'prod', amount: 420.0 },
    { service: 'RabbitMQ Cluster', env: 'prod', amount: 265.5 },
    { service: 'Worker Fleet', env: 'prod', amount: 510.25 },
    { service: 'Redis Cache', env: 'prod', amount: 115.0 },
    { service: 'Staging Cluster', env: 'staging', amount: 185.75 },
  ],
  null,
  2
);

interface CategoryBreakdownItem {
  group: string;
  count: number;
  sum?: number;
}

export function ReportStudioPage() {
  const [studioTab, setStudioTab] = useState<'reports' | 'pipelines' | 'docs' | 'pdf' | 'cleaner' | 'images' | 'comms'>('reports');
  const [title, setTitle] = useState('Daily Revenue & Usage Report');
  const [format, setFormat] = useState<'CSV' | 'SUMMARY'>('CSV');
  const [priority, setPriority] = useState<JobPriority>('HIGH');
  const [groupBy, setGroupBy] = useState('region');
  const [notifyWebhookUrl, setNotifyWebhookUrl] = useState('');
  const [scheduledFor, setScheduledFor] = useState('');
  const [datasetText, setDatasetText] = useState(SAMPLE_SALES_CSV);

  const [submitting, setSubmitting] = useState(false);
  const [burstBusy, setBurstBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [copiedCsv, setCopiedCsv] = useState(false);

  const [activeJob, setActiveJob] = useState<JobDetail | null>(null);
  const [notifyJob, setNotifyJob] = useState<JobDetail | null>(null);
  const [recentReports, setRecentReports] = useState<JobSummary[]>([]);

  const loadRecentReports = useCallback(async () => {
    try {
      const page = await apiClient.listJobs({ type: 'REPORT_GENERATION', page: 0, size: 6 });
      setRecentReports(page.content);
    } catch {
      // non-fatal sidebar history
    }
  }, []);

  useRealtimeEvents((evt) => {
    if (activeJob && evt.id === activeJob.id) {
      void apiClient.getJob(activeJob.id).then(setActiveJob).catch(() => {});
      void loadRecentReports();
    } else if (notifyJob && evt.id === notifyJob.id) {
      void apiClient.getJob(notifyJob.id).then(setNotifyJob).catch(() => {});
    } else if (evt.type === 'REPORT_GENERATION') {
      void loadRecentReports();
    }
  });

  useEffect(() => {
    void loadRecentReports();
  }, [loadRecentReports]);

  // Poll active report job until terminal state
  useEffect(() => {
    if (!activeJob) return;
    if (
      activeJob.status === 'COMPLETED' ||
      activeJob.status === 'DEAD' ||
      activeJob.status === 'FAILED' ||
      activeJob.status === 'CANCELLED'
    ) {
      return;
    }

    const timer = window.setInterval(async () => {
      try {
        const refreshed = await apiClient.getJob(activeJob.id);
        setActiveJob(refreshed);
        if (refreshed.status === 'COMPLETED' || refreshed.status === 'DEAD' || refreshed.status === 'FAILED') {
          void loadRecentReports();
        }
      } catch {
        // retry on next interval
      }
    }, 800);

    return () => window.clearInterval(timer);
  }, [activeJob, loadRecentReports]);

  // Poll chained webhook notification job if present in report result
  const notifyJobId =
    activeJob?.result && typeof activeJob.result.notifyJobId === 'string'
      ? activeJob.result.notifyJobId
      : null;

  useEffect(() => {
    if (!notifyJobId) {
      setNotifyJob(null);
      return;
    }

    let cancelled = false;
    async function pollNotify() {
      try {
        const job = await apiClient.getJob(notifyJobId!);
        if (!cancelled) {
          setNotifyJob(job);
        }
      } catch {
        // ignore transient lookup delay
      }
    }

    void pollNotify();
    const timer = window.setInterval(() => {
      if (
        notifyJob &&
        (notifyJob.status === 'COMPLETED' || notifyJob.status === 'DEAD' || notifyJob.status === 'CANCELLED')
      ) {
        return;
      }
      void pollNotify();
    }, 1200);

    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [notifyJobId, notifyJob?.status]);

  async function handleFileUpload(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    setError(null);
    const content = await file.text();
    setDatasetText(content.trim());
    const cleanBase = file.name.replace(/\.[^/.]+$/, '').replace(/[_-]+/g, ' ');
    if (cleanBase) {
      setTitle(cleanBase.replace(/\b\w/g, (c) => c.toUpperCase()));
    }
    setGroupBy('');
    setNotice(`Loaded ${file.name} (${file.size.toLocaleString()} bytes)`);
  }

  function buildPayload(): Record<string, unknown> {
    const trimmed = datasetText.trim();
    if (!trimmed) {
      throw new Error('Please upload or paste CSV or JSON data before generating a report.');
    }

    const payload: Record<string, unknown> = {
      title: title.trim() || 'TaskMesh Report',
      format,
    };

    if (groupBy.trim()) {
      payload.groupBy = groupBy.trim();
    }
    if (notifyWebhookUrl.trim()) {
      payload.notifyWebhookUrl = notifyWebhookUrl.trim();
    }

    if (trimmed.startsWith('[') || trimmed.startsWith('{')) {
      const parsed = JSON.parse(trimmed);
      if (Array.isArray(parsed)) {
        payload.records = parsed;
      } else if (parsed && typeof parsed === 'object' && Array.isArray((parsed as Record<string, unknown>).records)) {
        Object.assign(payload, parsed);
      } else {
        payload.records = [parsed];
      }
    } else {
      payload.csvText = trimmed;
    }

    return payload;
  }

  async function handleGenerate(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setNotice(null);

    let payload: Record<string, unknown>;
    try {
      payload = buildPayload();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Invalid dataset format.');
      return;
    }

    setSubmitting(true);
    try {
      if (scheduledFor.trim()) {
        const scheduled = await apiClient.createScheduledJob({
          type: 'REPORT_GENERATION',
          priority,
          payload,
          maxAttempts: 3,
          scheduledFor: new Date(scheduledFor).toISOString(),
        });
        setNotice(`Scheduled report "${title}" for ${formatDateTime(scheduled.scheduledFor)}.`);
        setScheduledFor('');
      } else {
        const { job } = await apiClient.createJob({
          type: 'REPORT_GENERATION',
          priority,
          payload,
          maxAttempts: 3,
        });
        setActiveJob(job);
        setNotice(null);
        void loadRecentReports();
      }
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to submit report job.');
    } finally {
      setSubmitting(false);
    }
  }

  async function handleRunWorkerBurst() {
    setError(null);
    setNotice(null);
    setBurstBusy(true);
    try {
      const regions = ['North America', 'Europe', 'Asia Pacific', 'Latin America'];
      const created = await Promise.all(
        regions.map((regionName, idx) =>
          apiClient.createJob({
            type: 'REPORT_GENERATION',
            priority: idx === 0 ? 'HIGH' : 'MEDIUM',
            payload: {
              title: `${regionName} Q4 Report`,
              format: 'CSV',
              groupBy: 'category',
              records: [
                { category: 'Compute', region: regionName, amount: 850 + idx * 140 },
                { category: 'Storage', region: regionName, amount: 310 + idx * 75 },
                { category: 'Networking', region: regionName, amount: 195 + idx * 45 },
              ],
            },
            maxAttempts: 3,
          })
        )
      );
      setActiveJob(created[0].job);
      setNotice(`Dispatched ${created.length} concurrent report jobs across workers!`);
      void loadRecentReports();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Failed to launch report batch.');
    } finally {
      setBurstBusy(false);
    }
  }

  async function handleSelectRecent(jobId: string) {
    try {
      const detail = await apiClient.getJob(jobId);
      setActiveJob(detail);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : 'Unable to load report.');
    }
  }

  const result = activeJob?.result ?? null;
  const metrics = (result?.metrics as Record<string, unknown> | undefined) ?? undefined;
  const csvContent = typeof result?.csvContent === 'string' ? result.csvContent : '';
  const breakdown = Array.isArray(result?.categoryBreakdown)
    ? (result.categoryBreakdown as CategoryBreakdownItem[])
    : [];
  const columnStats = (result?.columnStats as Record<string, Record<string, unknown>> | undefined) ?? undefined;
  const reportTitle = typeof result?.reportTitle === 'string' ? result.reportTitle : title;
  const csvPreview = csvContent ? parseCsvRowsForPreview(csvContent, 8) : { headers: [], rows: [] };
  const maxBreakdownSum = Math.max(
    1,
    ...breakdown.map((b) => (typeof b.sum === 'number' ? b.sum : b.count))
  );

  function handleCopyCsv() {
    if (!csvContent) return;
    void navigator.clipboard.writeText(csvContent);
    setCopiedCsv(true);
    window.setTimeout(() => setCopiedCsv(false), 1800);
  }

  return (
    <div className="space-y-6">
      {/* Studio Header */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <h1 className="text-xl font-semibold text-slate-900">TaskMesh Automation Studio</h1>
            <span className="rounded-full bg-emerald-50 px-2.5 py-0.5 text-xs font-medium text-emerald-700 ring-1 ring-emerald-200">
              8 Real Background Capabilities + SSE
            </span>
          </div>
          <p className="mt-0.5 text-sm text-slate-500">
            Generate CSV reports &amp; PDF invoices, run chained pipelines, clean datasets, summarize PDFs, process images, and deliver emails &amp; webhooks.
          </p>
        </div>

        <button
          type="button"
          disabled={burstBusy}
          onClick={() => void handleRunWorkerBurst()}
          className="inline-flex items-center gap-1.5 rounded-md border border-slate-300 bg-white px-3.5 py-2 text-sm font-medium text-slate-800 shadow-sm hover:bg-slate-50 disabled:opacity-50"
        >
          <Zap className="h-4 w-4 text-amber-500" />
          {burstBusy ? 'Dispatching...' : 'Run 4-Report Batch Demo'}
        </button>
      </div>

      {/* Mode Switcher */}
      <div className="flex flex-wrap gap-2 border-b border-slate-200 pb-3">
        {[
          { id: 'reports', label: 'Reports & CSV', icon: FileSpreadsheet },
          { id: 'pipelines', label: 'Workflow Pipelines', icon: GitBranch },
          { id: 'docs', label: 'Document AI & PDFs', icon: Brain },
          { id: 'pdf', label: 'PDF Invoices', icon: FileText },
          { id: 'cleaner', label: 'Data Cleaner (ETL)', icon: Filter },
          { id: 'images', label: 'Image Studio', icon: ImageIcon },
          { id: 'comms', label: 'Emails & Webhooks', icon: Mail },
        ].map((tabItem) => {
          const Icon = tabItem.icon;
          const active = studioTab === tabItem.id;
          return (
            <button
              key={tabItem.id}
              type="button"
              onClick={() => {
                setStudioTab(tabItem.id as typeof studioTab);
                setError(null);
              }}
              className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-xs font-medium transition-colors ${
                active
                  ? 'bg-slate-900 text-white shadow-sm'
                  : 'border border-slate-200 bg-white text-slate-700 hover:bg-slate-50'
              }`}
            >
              <Icon className="h-3.5 w-3.5" />
              {tabItem.label}
            </button>
          );
        })}
      </div>

      {error && <ErrorBanner message={error} />}
      {notice && (
        <div className="flex items-center gap-2 rounded-lg border border-sky-200 bg-sky-50 px-4 py-2.5 text-sm text-sky-900">
          <Sparkles className="h-4 w-4 shrink-0 text-sky-600" />
          <span>{notice}</span>
        </div>
      )}

      {studioTab === 'pipelines' && <WorkflowPipelinePanel onError={setError} />}
      {studioTab === 'docs' && <DocumentAiPanel onError={setError} />}
      {studioTab === 'pdf' && <PdfInvoicePanel onError={setError} />}
      {studioTab === 'cleaner' && <DataCleanerPanel onError={setError} />}
      {studioTab === 'images' && <ImageStudioPanel onError={setError} />}
      {studioTab === 'comms' && <CommsStudioPanel onError={setError} />}

      {studioTab === 'reports' && (
      <>
      <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
        {/* Left: Dataset & Delivery Builder */}
        <form
          onSubmit={handleGenerate}
          className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-5"
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 text-sm font-semibold text-slate-900">
              <FileSpreadsheet className="h-4 w-4 text-slate-700" />
              1. Input Dataset
            </h2>
            <label className="inline-flex cursor-pointer items-center gap-1.5 rounded-md border border-slate-300 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-100">
              <Upload className="h-3.5 w-3.5" />
              Upload CSV / JSON
              <input
                type="file"
                accept=".csv,.json,.txt"
                onChange={handleFileUpload}
                className="sr-only"
              />
            </label>
          </div>

          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              onClick={() => {
                setTitle('Daily Revenue & Usage Report');
                setGroupBy('region');
                setDatasetText(SAMPLE_SALES_CSV);
                setNotice(null);
              }}
              className="rounded-md bg-slate-100 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-200"
            >
              Sample: Sales CSV
            </button>
            <button
              type="button"
              onClick={() => {
                setTitle('Infrastructure Cost Breakdown');
                setGroupBy('env');
                setDatasetText(SAMPLE_COSTS_JSON);
                setNotice(null);
              }}
              className="rounded-md bg-slate-100 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-200"
            >
              Sample: Cloud Costs JSON
            </button>
          </div>

          <div>
            <textarea
              rows={8}
              value={datasetText}
              onChange={(e) => setDatasetText(e.target.value)}
              placeholder="Paste CSV rows (with header) or JSON array of objects..."
              className="w-full rounded-lg border border-slate-300 p-3 font-mono text-xs text-slate-800 focus:border-slate-900 focus:outline-none"
            />
          </div>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <div className="sm:col-span-2">
              <label className="block text-xs font-medium text-slate-700">Report Title</label>
              <input
                type="text"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                required
                className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
              />
            </div>

            <div>
              <label className="block text-xs font-medium text-slate-700">Output Format</label>
              <select
                value={format}
                onChange={(e) => setFormat(e.target.value as 'CSV' | 'SUMMARY')}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
              >
                <option value="CSV">Downloadable CSV</option>
                <option value="SUMMARY">Summary Metrics</option>
              </select>
            </div>

            <div>
              <label className="block text-xs font-medium text-slate-700">Queue Priority</label>
              <select
                value={priority}
                onChange={(e) => setPriority(e.target.value as JobPriority)}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
              >
                <option value="HIGH">HIGH (Fast Track)</option>
                <option value="MEDIUM">MEDIUM (Standard)</option>
                <option value="LOW">LOW (Batch)</option>
              </select>
            </div>

            <div>
              <label className="block text-xs font-medium text-slate-700">
                Group By Column <span className="text-slate-400">(optional)</span>
              </label>
              <input
                type="text"
                value={groupBy}
                onChange={(e) => setGroupBy(e.target.value)}
                placeholder="Auto-detect (e.g. region)"
                className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
              />
            </div>

            <div>
              <label className="block text-xs font-medium text-slate-700">
                Schedule Later <span className="text-slate-400">(optional)</span>
              </label>
              <input
                type="datetime-local"
                value={scheduledFor}
                onChange={(e) => setScheduledFor(e.target.value)}
                className="mt-1 w-full rounded-md border border-slate-300 px-2.5 py-1.5 text-xs focus:border-slate-900 focus:outline-none"
              />
            </div>

            <div className="sm:col-span-2">
              <div className="flex items-center justify-between">
                <label className="block text-xs font-medium text-slate-700">
                  Notify Webhook URL When Ready <span className="text-slate-400">(optional)</span>
                </label>
                <button
                  type="button"
                  onClick={() => setNotifyWebhookUrl('https://httpbin.org/post')}
                  className="text-[11px] font-medium text-sky-700 hover:underline"
                >
                  Use test webhook (httpbin.org)
                </button>
              </div>
              <input
                type="url"
                value={notifyWebhookUrl}
                onChange={(e) => setNotifyWebhookUrl(e.target.value)}
                placeholder="https://discord.com/api/webhooks/... or https://httpbin.org/post"
                className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm focus:border-slate-900 focus:outline-none"
              />
            </div>
          </div>

          <button
            type="submit"
            disabled={submitting}
            className="inline-flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
          >
            {scheduledFor.trim() ? <Clock className="h-4 w-4" /> : <Play className="h-4 w-4" />}
            {submitting
              ? 'Submitting to Worker Queue...'
              : scheduledFor.trim()
                ? 'Schedule Report Generation'
                : 'Generate Report'}
          </button>
        </form>

        {/* Right: Formatted Results & Download Panel */}
        <div className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-7">
          {!activeJob ? (
            <div className="flex h-full min-h-[360px] flex-col items-center justify-center text-center">
              <FileSpreadsheet className="h-10 w-10 text-slate-300" />
              <h3 className="mt-3 text-sm font-semibold text-slate-900">Ready to Build a Report</h3>
              <p className="mt-1 max-w-md text-xs text-slate-500">
                Click <strong>Generate Report</strong> on the left to watch a background worker parse your data, compute statistics, generate a downloadable CSV, and optionally fire a completion webhook.
              </p>
            </div>
          ) : (
            <div className="space-y-5">
              {/* Job Header */}
              <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 pb-4">
                <div>
                  <div className="flex flex-wrap items-center gap-2">
                    <h2 className="text-base font-semibold text-slate-900">{reportTitle}</h2>
                    <JobStatusBadge status={activeJob.status} />
                    <PriorityBadge priority={activeJob.priority} />
                  </div>
                  <div className="mt-1 flex items-center gap-3 text-xs text-slate-500">
                    <span className="font-mono">Job #{shortId(activeJob.id)}</span>
                    <span>&middot;</span>
                    <span>Submitted {formatRelativeTime(activeJob.createdAt)}</span>
                    <Link
                      to={`/jobs/${activeJob.id}`}
                      className="inline-flex items-center gap-1 font-medium text-slate-700 hover:text-slate-900"
                    >
                      Execution Trace <ExternalLink className="h-3 w-3" />
                    </Link>
                  </div>
                </div>

                {activeJob.status === 'COMPLETED' && csvContent && (
                  <div className="flex items-center gap-2">
                    <button
                      type="button"
                      onClick={handleCopyCsv}
                      className="inline-flex items-center gap-1.5 rounded-md border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-50"
                    >
                      <Copy className="h-3.5 w-3.5" />
                      {copiedCsv ? 'Copied!' : 'Copy CSV'}
                    </button>
                    <button
                      type="button"
                      onClick={() => downloadCsvFile(reportTitle, csvContent)}
                      className="inline-flex items-center gap-1.5 rounded-md bg-emerald-600 px-3.5 py-1.5 text-xs font-medium text-white hover:bg-emerald-700"
                    >
                      <Download className="h-3.5 w-3.5" />
                      Download CSV
                    </button>
                  </div>
                )}
              </div>

              {/* Error or In-Progress States */}
              {activeJob.lastError && (
                <div className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-xs text-rose-800">
                  {activeJob.lastError}
                </div>
              )}

              {(activeJob.status === 'CREATED' ||
                activeJob.status === 'QUEUED' ||
                activeJob.status === 'PROCESSING') && (
                <div className="rounded-lg border border-slate-200 bg-slate-50 p-6 text-center text-sm text-slate-600">
                  Worker is processing dataset in the background...
                </div>
              )}

              {/* Completed KPI Cards */}
              {activeJob.status === 'COMPLETED' && metrics && (
                <>
                  <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                    <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-3">
                      <div className="text-[11px] font-medium uppercase text-slate-500">Rows</div>
                      <div className="mt-1 text-xl font-semibold text-slate-900">
                        {String(metrics.recordCount ?? 0)}
                      </div>
                    </div>
                    <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-3">
                      <div className="text-[11px] font-medium uppercase text-slate-500">Total Sum</div>
                      <div className="mt-1 text-xl font-semibold text-slate-900">
                        {metrics.sum !== undefined ? Number(metrics.sum).toLocaleString() : '—'}
                      </div>
                    </div>
                    <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-3">
                      <div className="text-[11px] font-medium uppercase text-slate-500">Average</div>
                      <div className="mt-1 text-xl font-semibold text-slate-900">
                        {metrics.average !== undefined ? Number(metrics.average).toLocaleString() : '—'}
                      </div>
                    </div>
                    <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-3">
                      <div className="text-[11px] font-medium uppercase text-slate-500">Min / Max</div>
                      <div className="mt-1 text-sm font-semibold text-slate-900">
                        {metrics.min !== undefined ? `${metrics.min} / ${metrics.max}` : '—'}
                      </div>
                    </div>
                  </div>

                  {/* Category Breakdown Bars */}
                  {breakdown.length > 0 && (
                    <div className="rounded-lg border border-slate-200 p-4">
                      <div className="mb-3 flex items-center justify-between text-xs font-semibold text-slate-800">
                        <span>
                          Breakdown by <span className="font-mono">{String(result?.groupByColumn ?? 'group')}</span>
                        </span>
                        {typeof result?.valueColumn === 'string' && (
                          <span className="font-normal text-slate-500">
                            Metric: <span className="font-mono">{result.valueColumn}</span>
                          </span>
                        )}
                      </div>
                      <div className="space-y-2.5">
                        {breakdown.map((item) => {
                          const val = typeof item.sum === 'number' ? item.sum : item.count;
                          const pct = Math.max(4, Math.round((val / maxBreakdownSum) * 100));
                          return (
                            <div key={item.group} className="space-y-1">
                              <div className="flex items-center justify-between text-xs">
                                <span className="font-medium text-slate-700">{item.group}</span>
                                <span className="font-mono text-slate-600">
                                  {typeof item.sum === 'number' ? item.sum.toLocaleString() : `${item.count} rows`} ({item.count} rows)
                                </span>
                              </div>
                              <div className="h-2 w-full overflow-hidden rounded-full bg-slate-100">
                                <div
                                  className="h-full rounded-full bg-slate-800"
                                  style={{ width: `${pct}%` }}
                                />
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  )}

                  {/* Per-Column Stats */}
                  {columnStats && Object.keys(columnStats).length > 1 && (
                    <div className="flex flex-wrap gap-2">
                      {Object.entries(columnStats).map(([col, stats]) => (
                        <div
                          key={col}
                          className="rounded-md border border-slate-200 bg-slate-50 px-3 py-1.5 text-xs"
                        >
                          <span className="font-mono font-semibold text-slate-800">{col}</span>:{' '}
                          <span className="text-slate-600">
                            sum {String(stats.sum)} &middot; avg {String(stats.average)}
                          </span>
                        </div>
                      ))}
                    </div>
                  )}

                  {/* Formatted Data Preview Table */}
                  {csvPreview.headers.length > 0 && (
                    <div className="overflow-hidden rounded-lg border border-slate-200">
                      <div className="flex items-center justify-between bg-slate-50 px-3.5 py-2 text-xs font-semibold text-slate-700">
                        <span>Generated CSV Table Preview</span>
                        <span className="font-mono font-normal text-slate-500">
                          SHA-256: {String(result?.checksumSha256 ?? '').slice(0, 12)}...
                        </span>
                      </div>
                      <div className="overflow-x-auto">
                        <table className="min-w-full divide-y divide-slate-200 text-left text-xs">
                          <thead className="bg-white text-slate-500">
                            <tr>
                              {csvPreview.headers.map((header, idx) => (
                                <th key={idx} className="px-3 py-2 font-medium">
                                  {header}
                                </th>
                              ))}
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 bg-white">
                            {csvPreview.rows.map((row, rIdx) => (
                              <tr key={rIdx}>
                                {row.map((cell, cIdx) => (
                                  <td key={cIdx} className="whitespace-nowrap px-3 py-2 text-slate-700">
                                    {cell}
                                  </td>
                                ))}
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>
                  )}

                  {/* Chained Webhook Notification Status */}
                  {notifyJobId && (
                    <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-xs">
                      <div className="flex items-center gap-2">
                        <Bell className="h-4 w-4 text-slate-700" />
                        <div>
                          <div className="font-semibold text-slate-900">Webhook Notification</div>
                          <div className="text-slate-500">
                            Target: <span className="font-mono">{String(result?.notifyWebhookUrl ?? '')}</span>
                          </div>
                        </div>
                      </div>
                      <div className="flex items-center gap-2">
                        {notifyJob?.status === 'COMPLETED' ? (
                          <span className="inline-flex items-center gap-1 rounded-full bg-emerald-100 px-2.5 py-0.5 font-medium text-emerald-800">
                            <CheckCircle2 className="h-3.5 w-3.5" />
                            Delivered HTTP {String(notifyJob.result?.statusCode ?? 200)} ({String(notifyJob.result?.responseTimeMs ?? '—')} ms)
                          </span>
                        ) : notifyJob ? (
                          <JobStatusBadge status={notifyJob.status} />
                        ) : (
                          <span className="text-slate-500">Dispatching...</span>
                        )}
                        <Link
                          to={`/jobs/${notifyJobId}`}
                          className="font-medium text-slate-700 hover:text-slate-900 hover:underline"
                        >
                          Inspect
                        </Link>
                      </div>
                    </div>
                  )}
                </>
              )}
            </div>
          )}
        </div>
      </div>

      {/* Recent Generated Reports */}
      <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
        <div className="flex items-center justify-between border-b border-slate-200 px-5 py-3">
          <h2 className="text-sm font-semibold text-slate-900">Recent Generated Reports</h2>
          <Link to="/jobs" className="text-xs font-medium text-slate-600 hover:text-slate-900">
            View all jobs &rarr;
          </Link>
        </div>
        {recentReports.length === 0 ? (
          <div className="p-6 text-center text-xs text-slate-500">
            No reports generated yet. Submit your first dataset above!
          </div>
        ) : (
          <div className="divide-y divide-slate-100">
            {recentReports.map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => void handleSelectRecent(item.id)}
                className="flex w-full items-center justify-between px-5 py-3 text-left text-xs hover:bg-slate-50"
              >
                <div className="flex items-center gap-3">
                  <FileSpreadsheet className="h-4 w-4 text-slate-400" />
                  <div>
                    <div className="font-mono font-medium text-slate-800">{shortId(item.id)}</div>
                    <div className="text-slate-500">{formatRelativeTime(item.createdAt)}</div>
                  </div>
                </div>
                <div className="flex items-center gap-2">
                  <PriorityBadge priority={item.priority} />
                  <JobStatusBadge status={item.status} />
                </div>
              </button>
            ))}
          </div>
        )}
      </div>
      </>
      )}
    </div>
  );
}
