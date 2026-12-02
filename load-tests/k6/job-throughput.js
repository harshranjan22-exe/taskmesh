import http from 'k6/http';
import { check } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:3000';
const VUS = Number(__ENV.VUS || 10);
const ITERATIONS = Number(__ENV.ITERATIONS || 200);
const JOB_DELAY_MS = Number(__ENV.JOB_DELAY_MS || 0);
const PRIORITY = __ENV.PRIORITY || 'MEDIUM';
const BATCH_TAG = __ENV.BATCH_TAG || `k6-${Date.now()}`;

const submitDuration = new Trend('job_submit_duration_ms', true);
const jobsSubmitted = new Counter('jobs_submitted_total');

export const options = {
  scenarios: {
    job_burst: {
      executor: 'shared-iterations',
      vus: VUS,
      iterations: ITERATIONS,
      maxDuration: '5m',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<2000'],
    job_submit_duration_ms: ['p(95)<2000'],
  },
};

export function setup() {
  if (__ENV.AUTH_TOKEN) {
    return { token: __ENV.AUTH_TOKEN, email: __ENV.BENCH_EMAIL || 'provided-token' };
  }

  const email = __ENV.BENCH_EMAIL || `bench-${Date.now()}@taskmesh.dev`;
  const password = __ENV.BENCH_PASSWORD || 'BenchmarkPass123!';
  const res = http.post(
    `${BASE_URL}/api/v1/auth/register`,
    JSON.stringify({
      name: 'Load Benchmark User',
      email,
      password,
    }),
    { headers: { 'Content-Type': 'application/json' } }
  );

  if (res.status !== 201 && res.status !== 200) {
    throw new Error(`Failed to register benchmark user (${res.status}): ${res.body}`);
  }

  const body = JSON.parse(res.body);
  return {
    token: body.accessToken,
    email,
    userId: body.user?.id || null,
  };
}

export default function (data) {
  const payload = {
    operation: 'UPPERCASE',
    text: `taskmesh benchmark ${BATCH_TAG} vu=${__VU} iter=${__ITER}`,
  };
  if (JOB_DELAY_MS > 0) {
    payload.delayMs = JOB_DELAY_MS;
  }

  const reqBody = JSON.stringify({
    type: 'TEXT_PROCESSING',
    priority: PRIORITY,
    payload,
  });

  const res = http.post(`${BASE_URL}/api/v1/jobs`, reqBody, {
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${data.token}`,
    },
    tags: { name: 'submit_job' },
  });

  submitDuration.add(res.timings.duration);

  const ok = check(res, {
    'status is 201': (r) => r.status === 201,
    'has job id': (r) => {
      try {
        return Boolean(JSON.parse(r.body).id);
      } catch (_) {
        return false;
      }
    },
  });

  if (ok) {
    jobsSubmitted.add(1);
  }
}

export function handleSummary(data) {
  const summary = {
    batchTag: BATCH_TAG,
    vus: VUS,
    iterations: ITERATIONS,
    jobDelayMs: JOB_DELAY_MS,
    priority: PRIORITY,
    httpReqs: data.metrics.http_reqs?.values?.count || 0,
    httpReqsRate: data.metrics.http_reqs?.values?.rate || 0,
    httpReqFailedRate: data.metrics.http_req_failed?.values?.rate || 0,
    submitAvgMs: data.metrics.job_submit_duration_ms?.values?.avg || 0,
    submitP95Ms: data.metrics.job_submit_duration_ms?.values?.['p(95)'] || 0,
    jobsSubmitted: data.metrics.jobs_submitted_total?.values?.count || 0,
  };

  return {
    stdout: `\n[k6-summary-json] ${JSON.stringify(summary)}\n`,
  };
}
