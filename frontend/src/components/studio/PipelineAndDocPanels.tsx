import { useCallback, useEffect, useState, type ChangeEvent, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import {
  ArrowRight,
  Brain,
  CheckCircle2,
  Download,
  ExternalLink,
  GitBranch,
  Loader2,
  Play,
  Sparkles,
  Upload,
  XCircle,
} from 'lucide-react';
import { apiClient, ApiClientError } from '../../api/client';
import { JobStatusBadge } from '../StatusBadges';
import { useRealtimeEvents } from '../../lib/useRealtimeEvents';
import { formatRelativeTime, shortId } from '../../lib/format';
import type { CreateWorkflowInput, JobDetail, WorkflowDetail } from '../../types/taskmesh';

const WORKFLOW_PRESETS: Array<{ id: string; label: string; description: string; input: CreateWorkflowInput }> = [
  {
    id: 'ecommerce',
    label: 'E-Commerce Order Pipeline (4 Steps)',
    description: 'Clean CSV Orders -> Generate PDF Invoice -> Email Receipt (w/ PDF) -> Notify Webhook',
    input: {
      name: 'E-Commerce Order Fulfillment Pipeline',
      steps: [
        {
          name: 'Clean & Deduplicate Order CSV',
          type: 'DATA_CLEANING',
          priority: 'HIGH',
          payload: {
            csvText:
              'customer,email,amount\n  Alice  ,ALICE@Acme.com,120.00\nAlice,alice@acme.com,120.00\nBob,BOB@Corp.io,280.50',
            deduplicate: true,
            trimWhitespace: true,
            normalizeEmails: true,
          },
        },
        {
          name: 'Build PDF Summary Invoice',
          type: 'PDF_GENERATION',
          priority: 'HIGH',
          payload: {
            title: 'Order Batch Summary Invoice',
            invoiceNumber: 'INV-PIPE-2026',
            customerName: 'Fulfillment Batch',
            currency: 'USD',
            taxPercent: 10,
            items: [
              { name: 'Alice Order (#101)', quantity: 1, unitPrice: 120.0 },
              { name: 'Bob Order (#102)', quantity: 1, unitPrice: 280.5 },
            ],
          },
        },
        {
          name: 'Email Invoice to Customer',
          type: 'EMAIL_NOTIFICATION',
          priority: 'HIGH',
          payload: {
            to: 'customer@example.com',
            template: 'INVOICE_RECEIPT',
            invoiceNumber: 'INV-PIPE-2026',
          },
        },
        {
          name: 'Notify ERP Webhook',
          type: 'WEBHOOK_DELIVERY',
          priority: 'MEDIUM',
          payload: {
            url: 'https://httpbin.org/post',
            method: 'POST',
            body: { event: 'fulfillment.pipeline.completed' },
          },
        },
      ],
    },
  },
  {
    id: 'ai-pdf',
    label: 'PDF Generate -> AI Summarize -> Webhook (3 Steps)',
    description: 'Build PDF Audit Doc -> Extract Text & Summarize -> Push Digest Webhook',
    input: {
      name: 'Audit PDF -> AI Summary Pipeline',
      steps: [
        {
          name: 'Generate Security Audit PDF',
          type: 'PDF_GENERATION',
          priority: 'HIGH',
          payload: {
            title: 'Cloud Security Audit Q4',
            sections: [
              {
                heading: 'Summary',
                body: 'All Kubernetes and RabbitMQ nodes passed TLS verification. Security team must rotate API keys before January 15. Contact secops@taskmesh.dev for $1,500 compliance signoff.',
              },
            ],
          },
        },
        {
          name: 'Analyze & Summarize Content',
          type: 'DOCUMENT_INTELLIGENCE',
          priority: 'HIGH',
          payload: {
            title: 'Audit Findings Summary',
            text: 'All Kubernetes and RabbitMQ nodes passed TLS verification. Security team must rotate API keys before January 15. Redis cache hit ratio reached 96% under peak load. Contact secops@taskmesh.dev for compliance signoff.',
          },
        },
        {
          name: 'Broadcast Summary Webhook',
          type: 'WEBHOOK_DELIVERY',
          priority: 'MEDIUM',
          payload: {
            url: 'https://httpbin.org/post',
            method: 'POST',
            body: { event: 'audit.summarized' },
          },
        },
      ],
    },
  },
  {
    id: 'fintech',
    label: 'FinTech CSV ETL -> Revenue Report -> Webhook (3 Steps)',
    description: 'Clean Ledger CSV -> Compute Regional Report -> Trigger Webhook',
    input: {
      name: 'Nightly Financial Ledger Pipeline',
      steps: [
        {
          name: 'Clean Financial Ledger',
          type: 'DATA_CLEANING',
          priority: 'HIGH',
          payload: {
            csvText:
              'region,email,amount\nNorth,CFO@Fin.com,1400\nNorth,cfo@fin.com,1400\nSouth,Ops@Fin.com,2150\nWest,Risk@Fin.com,980',
            deduplicate: true,
          },
        },
        {
          name: 'Generate Analytics Report',
          type: 'REPORT_GENERATION',
          priority: 'HIGH',
          payload: {
            title: 'Cleaned Financial Ledger Report',
            format: 'CSV',
            groupBy: 'region',
          },
        },
        {
          name: 'Notify Finance Webhook',
          type: 'WEBHOOK_DELIVERY',
          priority: 'MEDIUM',
          payload: {
            url: 'https://httpbin.org/post',
            method: 'POST',
            body: { event: 'ledger.report.ready' },
          },
        },
      ],
    },
  },
];

export function WorkflowPipelinePanel({ onError }: { onError: (msg: string | null) => void }) {
  const [selectedPresetId, setSelectedPresetId] = useState('ecommerce');
  const [workflowName, setWorkflowName] = useState(WORKFLOW_PRESETS[0].input.name);
  const [stepsJson, setStepsJson] = useState(JSON.stringify(WORKFLOW_PRESETS[0].input.steps, null, 2));
  const [submitting, setSubmitting] = useState(false);
  const [activeWorkflow, setActiveWorkflow] = useState<WorkflowDetail | null>(null);
  const [recentWorkflows, setRecentWorkflows] = useState<WorkflowDetail[]>([]);

  const loadRecent = useCallback(async () => {
    try {
      const page = await apiClient.listWorkflows(0, 6);
      setRecentWorkflows(page.content);
    } catch {
      // ignore initial empty load error
    }
  }, []);

  useEffect(() => {
    void loadRecent();
  }, [loadRecent]);

  // Live SSE auto-refresh whenever active workflow or any step job emits an event
  const { connected: sseConnected } = useRealtimeEvents((evt) => {
    if (activeWorkflow && (evt.id === activeWorkflow.id || evt.workflowId === activeWorkflow.id)) {
      void apiClient.getWorkflow(activeWorkflow.id).then(setActiveWorkflow).catch(() => {});
      void loadRecent();
    } else if (evt.kind === 'WORKFLOW') {
      void loadRecent();
    }
  });

  // Light fallback poll while RUNNING if SSE isn't connected yet
  useEffect(() => {
    if (!activeWorkflow || activeWorkflow.status !== 'RUNNING') return;
    const timer = window.setInterval(() => {
      void apiClient.getWorkflow(activeWorkflow.id).then(setActiveWorkflow).catch(() => {});
    }, sseConnected ? 3000 : 1000);
    return () => window.clearInterval(timer);
  }, [activeWorkflow, sseConnected]);

  function selectPreset(presetId: string) {
    const found = WORKFLOW_PRESETS.find((p) => p.id === presetId);
    if (!found) return;
    setSelectedPresetId(presetId);
    setWorkflowName(found.input.name);
    setStepsJson(JSON.stringify(found.input.steps, null, 2));
  }

  async function handleRunWorkflow(e: FormEvent) {
    e.preventDefault();
    onError(null);
    let parsedSteps: CreateWorkflowInput['steps'];
    try {
      parsedSteps = JSON.parse(stepsJson) as CreateWorkflowInput['steps'];
      if (!Array.isArray(parsedSteps) || parsedSteps.length === 0) {
        throw new Error('Workflow steps must be a non-empty JSON array.');
      }
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Invalid workflow step JSON.');
      return;
    }

    setSubmitting(true);
    try {
      const created = await apiClient.createWorkflow({ name: workflowName, steps: parsedSteps });
      setActiveWorkflow(created);
      void loadRecent();
    } catch (err) {
      onError(err instanceof ApiClientError ? err.message : 'Failed to start workflow.');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="space-y-6">
      <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
        <form
          onSubmit={handleRunWorkflow}
          className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-5"
        >
          <div className="flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-sm font-semibold text-slate-900">
              <GitBranch className="h-4 w-4 text-slate-700" />
              Multi-Step Pipeline Builder
            </h2>
            <span
              className={`rounded-full px-2 py-0.5 text-[11px] font-medium ${
                sseConnected ? 'bg-emerald-50 text-emerald-700' : 'bg-slate-100 text-slate-600'
              }`}
            >
              {sseConnected ? 'SSE Live' : 'SSE Connecting'}
            </span>
          </div>

          <div className="space-y-1.5">
            <div className="text-xs font-medium text-slate-700">Choose a Production Pipeline Preset</div>
            <div className="grid grid-cols-1 gap-2">
              {WORKFLOW_PRESETS.map((preset) => (
                <button
                  key={preset.id}
                  type="button"
                  onClick={() => selectPreset(preset.id)}
                  className={`rounded-lg border p-2.5 text-left transition-colors ${
                    selectedPresetId === preset.id
                      ? 'border-slate-900 bg-slate-50'
                      : 'border-slate-200 hover:bg-slate-50'
                  }`}
                >
                  <div className="text-xs font-semibold text-slate-900">{preset.label}</div>
                  <div className="mt-0.5 text-[11px] text-slate-500">{preset.description}</div>
                </button>
              ))}
            </div>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700">Pipeline Name</label>
            <input
              type="text"
              required
              value={workflowName}
              onChange={(e) => setWorkflowName(e.target.value)}
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700">Step Definitions (JSON)</label>
            <textarea
              rows={7}
              value={stepsJson}
              onChange={(e) => setStepsJson(e.target.value)}
              className="mt-1 w-full rounded-md border border-slate-300 p-2.5 font-mono text-[11px] text-slate-800"
            />
          </div>

          <button
            type="submit"
            disabled={submitting}
            className="inline-flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
          >
            <Play className="h-4 w-4" />
            {submitting ? 'Launching Workflow...' : 'Run Multi-Step Pipeline'}
          </button>
        </form>

        <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-7">
          {!activeWorkflow ? (
            <div className="flex min-h-[340px] flex-col items-center justify-center text-center">
              <GitBranch className="h-10 w-10 text-slate-300" />
              <h3 className="mt-3 text-sm font-semibold text-slate-900">Watch Chained Workers Execute Step-by-Step</h3>
              <p className="mt-1 max-w-md text-xs text-slate-500">
                Each step automatically passes its output (cleaned CSVs, generated PDFs, analytics metrics) to the next background job over RabbitMQ + Outbox, streaming live progress over SSE.
              </p>
            </div>
          ) : (
            <div className="space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 pb-3">
                <div>
                  <div className="flex items-center gap-2">
                    <h3 className="text-base font-semibold text-slate-900">{activeWorkflow.name}</h3>
                    <span
                      className={`rounded-full px-2.5 py-0.5 text-xs font-medium ${
                        activeWorkflow.status === 'COMPLETED'
                          ? 'bg-emerald-100 text-emerald-800'
                          : activeWorkflow.status === 'FAILED'
                            ? 'bg-rose-100 text-rose-800'
                            : 'bg-sky-100 text-sky-800'
                      }`}
                    >
                      {activeWorkflow.status}
                    </span>
                  </div>
                  <div className="mt-1 font-mono text-xs text-slate-500">
                    Workflow #{shortId(activeWorkflow.id)} &middot; Step {activeWorkflow.currentStepIndex + 1} /{' '}
                    {activeWorkflow.totalSteps}
                  </div>
                </div>
              </div>

              {activeWorkflow.errorMessage && (
                <div className="rounded border border-rose-200 bg-rose-50 p-3 text-xs text-rose-800">
                  {activeWorkflow.errorMessage}
                </div>
              )}

              <div className="space-y-2.5">
                {activeWorkflow.steps.map((stepDef, idx) => {
                  const stepJob = activeWorkflow.stepJobs.find((_, jIdx) => jIdx === idx);
                  const stepStatus = stepJob?.status ?? 'PENDING';
                  const isDone = stepStatus === 'COMPLETED';
                  const isFailed = stepStatus === 'DEAD' || stepStatus === 'FAILED';
                  const isActive = stepStatus === 'PROCESSING' || stepStatus === 'QUEUED' || stepStatus === 'CREATED';

                  return (
                    <div
                      key={idx}
                      className={`flex flex-wrap items-center justify-between gap-2 rounded-lg border p-3.5 ${
                        isDone
                          ? 'border-emerald-200 bg-emerald-50/40'
                          : isFailed
                            ? 'border-rose-200 bg-rose-50/40'
                            : isActive
                              ? 'border-sky-200 bg-sky-50/40'
                              : 'border-slate-200 bg-slate-50/50'
                      }`}
                    >
                      <div className="flex items-center gap-3">
                        <div className="flex h-7 w-7 items-center justify-center rounded-full bg-white text-xs font-semibold text-slate-700 ring-1 ring-slate-200">
                          {isDone ? (
                            <CheckCircle2 className="h-4 w-4 text-emerald-600" />
                          ) : isFailed ? (
                            <XCircle className="h-4 w-4 text-rose-600" />
                          ) : isActive ? (
                            <Loader2 className="h-4 w-4 animate-spin text-sky-600" />
                          ) : (
                            idx + 1
                          )}
                        </div>
                        <div>
                          <div className="text-xs font-semibold text-slate-900">
                            {idx + 1}. {String(stepDef.name ?? stepDef.type)}
                          </div>
                          <div className="font-mono text-[11px] text-slate-500">{String(stepDef.type)}</div>
                        </div>
                      </div>

                      <div className="flex items-center gap-2">
                        {stepJob ? (
                          <>
                            <JobStatusBadge status={stepJob.status} />
                            {stepJob.status === 'COMPLETED' &&
                              (stepJob.type === 'PDF_GENERATION' ||
                                stepJob.type === 'REPORT_GENERATION' ||
                                stepJob.type === 'DATA_CLEANING') && (
                                <button
                                  type="button"
                                  onClick={() =>
                                    void apiClient.downloadJobArtifact(stepJob.id, `step-${idx + 1}-artifact`)
                                  }
                                  className="inline-flex items-center gap-1 rounded border border-emerald-300 bg-white px-2 py-0.5 text-[11px] font-medium text-emerald-800 hover:bg-emerald-50"
                                >
                                  <Download className="h-3 w-3" /> Artifact
                                </button>
                              )}
                            <Link
                              to={`/jobs/${stepJob.id}`}
                              className="inline-flex items-center gap-1 text-xs font-medium text-slate-700 hover:underline"
                            >
                              Trace <ExternalLink className="h-3 w-3" />
                            </Link>
                          </>
                        ) : (
                          <span className="text-xs text-slate-400">Waiting for previous step</span>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          )}
        </div>
      </div>

      {recentWorkflows.length > 0 && (
        <div className="overflow-hidden rounded-xl border border-slate-200 bg-white shadow-sm">
          <div className="border-b border-slate-200 px-5 py-3 text-sm font-semibold text-slate-900">
            Recent Workflow Executions
          </div>
          <div className="divide-y divide-slate-100">
            {recentWorkflows.map((wf) => (
              <button
                key={wf.id}
                type="button"
                onClick={() => setActiveWorkflow(wf)}
                className="flex w-full items-center justify-between px-5 py-3 text-left text-xs hover:bg-slate-50"
              >
                <div className="flex items-center gap-2">
                  <GitBranch className="h-4 w-4 text-slate-400" />
                  <span className="font-medium text-slate-900">{wf.name}</span>
                  <ArrowRight className="h-3 w-3 text-slate-400" />
                  <span className="text-slate-500">
                    {wf.totalSteps} steps &middot; {formatRelativeTime(wf.createdAt)}
                  </span>
                </div>
                <span className="font-mono font-medium text-slate-700">{wf.status}</span>
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}

const SAMPLE_DOCUMENT_TEXT = `TaskMesh Architecture & Q4 Engineering Review

Our distributed worker fleet processed 48,200 background jobs this quarter with 99.94% reliability. Under peak load testing, we discovered a HikariCP connection pool deadlock inside AFTER_COMMIT outbox publishing and resolved it using an asynchronous dispatch executor.

Action Items:
1. Engineering must migrate remaining one-time nightly exports to recurring cron schedules by December 20.
2. Security team is required to audit API key expiration policies and review webhook retry quotas ($1,200 budget allocated).
3. Reach out to platform@taskmesh.dev or check https://github.com/taskmesh/docs for rollout checklists.`;

export function DocumentAiPanel({ onError }: { onError: (msg: string | null) => void }) {
  const [title, setTitle] = useState('Q4 Architecture & Action Notes');
  const [text, setText] = useState(SAMPLE_DOCUMENT_TEXT);
  const [pdfBase64, setPdfBase64] = useState('');
  const [pdfName, setPdfName] = useState('');
  const [geminiApiKey, setGeminiApiKey] = useState('');
  const [maxSentences, setMaxSentences] = useState(3);
  const [submitting, setSubmitting] = useState(false);
  const [job, setJob] = useState<JobDetail | null>(null);

  useRealtimeEvents((evt) => {
    if (job && evt.id === job.id) {
      void apiClient.getJob(job.id).then(setJob).catch(() => {});
    }
  });

  useEffect(() => {
    if (!job || job.status === 'COMPLETED' || job.status === 'DEAD' || job.status === 'FAILED') return;
    const timer = window.setInterval(() => {
      void apiClient.getJob(job.id).then(setJob).catch(() => {});
    }, 900);
    return () => window.clearInterval(timer);
  }, [job]);

  function handlePdfUpload(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        if (file.name.toLowerCase().endsWith('.pdf')) {
          setPdfBase64(reader.result);
          setPdfName(file.name);
        } else {
          setPdfBase64('');
          setPdfName('');
          void file.text().then((t) => setText(t));
        }
        setTitle(file.name.replace(/\.[^/.]+$/, ''));
      }
    };
    reader.readAsDataURL(file);
  }

  async function handleAnalyze(e: FormEvent) {
    e.preventDefault();
    onError(null);
    setSubmitting(true);
    try {
      const payload: Record<string, unknown> = {
        title,
        maxSentences,
      };
      if (pdfBase64) {
        payload.pdfBase64 = pdfBase64;
      } else {
        payload.text = text;
      }
      if (geminiApiKey.trim()) {
        payload.geminiApiKey = geminiApiKey.trim();
      }
      const { job: created } = await apiClient.createJob({
        type: 'DOCUMENT_INTELLIGENCE',
        priority: 'HIGH',
        maxAttempts: 3,
        payload,
      });
      setJob(created);
    } catch (err) {
      onError(err instanceof ApiClientError ? err.message : 'Failed to submit document analysis.');
    } finally {
      setSubmitting(false);
    }
  }

  const res = job?.result ?? null;
  const keywords = Array.isArray(res?.topKeywords) ? (res.topKeywords as string[]) : [];
  const actionItems = Array.isArray(res?.actionItems) ? (res.actionItems as string[]) : [];
  const entities = (res?.entities as Record<string, string[]> | undefined) ?? undefined;

  return (
    <div className="grid grid-cols-1 gap-6 xl:grid-cols-12">
      <form
        onSubmit={handleAnalyze}
        className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-5"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="flex items-center gap-2 text-sm font-semibold text-slate-900">
            <Brain className="h-4 w-4 text-slate-700" />
            PDF Reader &amp; AI / NLP Summarizer
          </h2>
          <label className="inline-flex cursor-pointer items-center gap-1 rounded border border-slate-300 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-100">
            <Upload className="h-3.5 w-3.5" />
            Upload PDF / TXT
            <input type="file" accept=".pdf,.txt,.md" onChange={handlePdfUpload} className="sr-only" />
          </label>
        </div>

        <div>
          <label className="block text-xs font-medium text-slate-700">Document Title</label>
          <input
            type="text"
            required
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
          />
        </div>

        {pdfBase64 ? (
          <div className="flex items-center justify-between rounded-lg border border-sky-200 bg-sky-50 px-3 py-2 text-xs text-sky-900">
            <span>Loaded PDF: <strong>{pdfName}</strong></span>
            <button
              type="button"
              onClick={() => { setPdfBase64(''); setPdfName(''); }}
              className="font-medium underline"
            >
              Switch to Text
            </button>
          </div>
        ) : (
          <textarea
            rows={7}
            value={text}
            onChange={(e) => setText(e.target.value)}
            placeholder="Paste contract, article, or meeting notes..."
            className="w-full rounded-lg border border-slate-300 p-3 text-xs text-slate-800"
          />
        )}

        <div className="grid grid-cols-2 gap-3">
          <div>
            <label className="block text-xs font-medium text-slate-700">Summary Sentences</label>
            <input
              type="number"
              min={1}
              max={8}
              value={maxSentences}
              onChange={(e) => setMaxSentences(Number(e.target.value))}
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-slate-700">
              Gemini Key <span className="text-slate-400">(optional)</span>
            </label>
            <input
              type="password"
              value={geminiApiKey}
              onChange={(e) => setGeminiApiKey(e.target.value)}
              placeholder="Uses local NLP if blank"
              className="mt-1 w-full rounded-md border border-slate-300 px-3 py-1.5 text-xs"
            />
          </div>
        </div>

        <button
          type="submit"
          disabled={submitting}
          className="inline-flex w-full items-center justify-center gap-2 rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-medium text-white hover:bg-slate-800 disabled:opacity-50"
        >
          <Sparkles className="h-4 w-4" />
          {submitting ? 'Analyzing Document...' : 'Extract & Summarize Document'}
        </button>
      </form>

      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm xl:col-span-7">
        {!job ? (
          <div className="flex min-h-[320px] flex-col items-center justify-center text-center">
            <Brain className="h-10 w-10 text-slate-300" />
            <h3 className="mt-3 text-sm font-semibold text-slate-900">Document Insights Appear Here</h3>
            <p className="mt-1 max-w-md text-xs text-slate-500">
              Upload any `.pdf` or paste text to extract keywords, action items, emails/URLs/amounts, and an executive summary (works offline or via optional Gemini API key).
            </p>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 pb-3">
              <div className="flex items-center gap-2">
                <span className="text-base font-semibold text-slate-900">{String(res?.title ?? title)}</span>
                <JobStatusBadge status={job.status} />
                {typeof res?.summaryMode === 'string' && (
                  <span className="rounded bg-slate-100 px-2 py-0.5 font-mono text-[11px] text-slate-700">
                    {res.summaryMode}
                  </span>
                )}
              </div>
              {job.status === 'COMPLETED' && (
                <button
                  type="button"
                  onClick={() => void apiClient.downloadJobArtifact(job.id, `summary-${job.id}.txt`)}
                  className="inline-flex items-center gap-1.5 rounded-md bg-emerald-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-emerald-700"
                >
                  <Download className="h-3.5 w-3.5" />
                  Download Summary
                </button>
              )}
            </div>

            {job.lastError && (
              <div className="rounded border border-rose-200 bg-rose-50 p-3 text-xs text-rose-800">{job.lastError}</div>
            )}

            {job.status === 'COMPLETED' && res && (
              <div className="space-y-4">
                <div className="grid grid-cols-3 gap-3 text-xs">
                  <div className="rounded border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">Source / Pages</div>
                    <div className="font-semibold text-slate-900">
                      {String(res.sourceType)} ({String(res.pageCount)} pg)
                    </div>
                  </div>
                  <div className="rounded border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">Word Count</div>
                    <div className="font-semibold text-slate-900">{String(res.wordCount)} words</div>
                  </div>
                  <div className="rounded border border-slate-200 bg-slate-50 p-2.5">
                    <div className="text-slate-500">Reading Time</div>
                    <div className="font-semibold text-slate-900">~{String(res.estimatedReadingTimeMin)} min</div>
                  </div>
                </div>

                <div className="rounded-lg border border-slate-200 bg-slate-50/70 p-3.5">
                  <div className="text-xs font-semibold text-slate-900">Executive Summary</div>
                  <p className="mt-1.5 text-xs leading-relaxed text-slate-700">{String(res.summary ?? '')}</p>
                </div>

                {keywords.length > 0 && (
                  <div>
                    <div className="mb-1.5 text-xs font-semibold text-slate-800">Top Keywords</div>
                    <div className="flex flex-wrap gap-1.5">
                      {keywords.map((kw) => (
                        <span
                          key={kw}
                          className="rounded-full bg-slate-100 px-2.5 py-0.5 font-mono text-[11px] text-slate-700"
                        >
                          {kw}
                        </span>
                      ))}
                    </div>
                  </div>
                )}

                {actionItems.length > 0 && (
                  <div>
                    <div className="mb-1.5 text-xs font-semibold text-slate-800">Detected Action Items</div>
                    <ul className="list-disc space-y-1 pl-4 text-xs text-slate-700">
                      {actionItems.map((item, i) => (
                        <li key={i}>{item}</li>
                      ))}
                    </ul>
                  </div>
                )}

                {entities && (
                  <div className="flex flex-wrap gap-3 text-[11px] text-slate-600">
                    {entities.emails?.length > 0 && <span>Emails: {entities.emails.join(', ')}</span>}
                    {entities.amounts?.length > 0 && <span>Amounts: {entities.amounts.join(', ')}</span>}
                    {entities.urls?.length > 0 && <span>URLs: {entities.urls.join(', ')}</span>}
                  </div>
                )}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
