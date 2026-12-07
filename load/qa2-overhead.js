// QA2 performance measure: the gateway adds no more than 30 ms at p95 to a tool call at
// 100 calls per second (approval waits excluded: the tool used is low risk).
//
//   k6 run -e BASE=http://localhost:8080 -e TOOLS=http://localhost:8081 load/qa2-overhead.js
//
// Two scenarios run side by side for 2 minutes each at 100 requests/second:
//   via_gateway: tools/call get_order through AgentGate (ops-bot, low risk)
//   direct:      the same downstream endpoint called directly, for comparison
// "gateway_overhead_ms" comes from the X-AgentGate-Overhead-Ms header: total time inside the
// gateway minus time spent waiting for the downstream. The threshold fails the run if p95 > 30.
import http from 'k6/http';
import encoding from 'k6/encoding';
import { check } from 'k6';
import { Trend, Rate } from 'k6/metrics';

const BASE = __ENV.BASE || 'http://localhost:8080';
const TOOLS = __ENV.TOOLS || 'http://localhost:8081';
const SECRET = __ENV.OPS_BOT_SECRET || 'ops-bot-dev-secret';
const ADMIN_PASSWORD = __ENV.AGENTGATE_ADMIN_PASSWORD || 'admin-dev-password';
const DURATION = __ENV.DURATION || '2m';

const overhead = new Trend('gateway_overhead_ms', true);
const viaGateway = new Trend('latency_via_gateway_ms', true);
const direct = new Trend('latency_direct_ms', true);
const failures = new Rate('tool_call_failures');

export const options = {
  scenarios: {
    via_gateway: { executor: 'constant-arrival-rate', rate: 100, timeUnit: '1s', duration: DURATION,
                   preAllocatedVUs: 50, maxVUs: 200, exec: 'gateway' },
    direct: { executor: 'constant-arrival-rate', rate: 100, timeUnit: '1s', duration: DURATION,
              preAllocatedVUs: 50, maxVUs: 200, exec: 'directCall' },
  },
  thresholds: {
    gateway_overhead_ms: ['p(95)<30'],
    tool_call_failures: ['rate<0.01'],
  },
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  // The default agent rate limit is 50 calls/s; raise it for ops-bot for this test (admin API).
  const auth = { headers: { Authorization: 'Basic ' + encoding.b64encode('admin:' + ADMIN_PASSWORD),
                            'Content-Type': 'application/json' } };
  const update = http.put(`${BASE}/api/admin/agents/ops-bot`, JSON.stringify({ ratePerSecond: 1000 }), auth);
  check(update, { 'raised ops-bot rate limit': (r) => r.status === 200 });

  const res = http.post(`${BASE}/oauth2/token`,
    { grant_type: 'client_credentials', client_id: 'ops-bot', client_secret: SECRET });
  check(res, { 'got token': (r) => r.status === 200 });
  return { token: res.json('access_token') };
}

function customer() {
  const i = 1 + Math.floor(Math.random() * 50);
  return { cid: `C${1000 + i}`, oid: `O${5000 + (i - 1) * 3 + 1}` };
}

export function gateway(data) {
  const { cid, oid } = customer();
  const body = JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/call',
    params: { name: 'get_order', arguments: { orderId: oid, customerId: cid } } });
  const res = http.post(`${BASE}/mcp`, body, { headers: {
    'Content-Type': 'application/json', Authorization: `Bearer ${data.token}` } });
  const ok = res.status === 200 && res.json('result.isError') === false;
  failures.add(!ok);
  if (ok) {
    overhead.add(Number(res.headers['X-Agentgate-Overhead-Ms'] || res.headers['X-AgentGate-Overhead-Ms']));
    viaGateway.add(res.timings.duration);
  }
}

export function directCall() {
  const { cid, oid } = customer();
  const res = http.get(`${TOOLS}/orders/${oid}?customerId=${cid}`);
  if (res.status === 200) direct.add(res.timings.duration);
}

export function handleSummary(data) {
  return {
    'evidence/raw/qa2-summary.json': JSON.stringify(data, null, 2),
    stdout: `\nQA2 gateway overhead p95 = ${data.metrics.gateway_overhead_ms.values['p(95)']} ms `
      + `(threshold 30 ms)\nlatency via gateway p95 = ${data.metrics.latency_via_gateway_ms.values['p(95)']} ms, `
      + `direct p95 = ${data.metrics.latency_direct_ms.values['p(95)']} ms\n`,
  };
}
