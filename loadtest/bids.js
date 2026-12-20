// DOAS load test: many bidders hammering a small set of hot auctions through the nginx edge,
// while an admin closes auctions mid-flight so two-phase commits run under load.
//
// Run through loadtest/run.sh, which starts a throwaway cluster, kills nodes while this runs
// (loadtest/chaos.sh) and checks the database afterwards (loadtest/check.sql).

import http from 'k6/http';
import { check } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://web';
const BIDDERS = Number(__ENV.BIDDERS || 60);
const AUCTIONS = Number(__ENV.AUCTIONS || 30);
const DURATION = __ENV.DURATION || '3m';
const VUS = Number(__ENV.VUS || 60);
const RUN_ID = __ENV.RUN_ID || String(Date.now()).slice(-6);

const accepted = new Counter('bids_accepted');
const rejected = new Counter('bids_rejected');       // business rule said no (expected under contention)
const failed = new Counter('bids_failed');           // 5xx or no response (what chaos is allowed to cause)
const bidLatency = new Trend('bid_latency', true);   // accepted bids only, end to end through nginx
const closes = new Counter('auctions_closed');
// Why requests failed: no answer at all, nginx gave up on a node, or the node errored.
const failedBy = Object.fromEntries(['0', '500', '502', '503', '504', 'other'].map((s) => [s, new Counter(`failed_status_${s}`)]));
const failedStatus = (st) => (failedBy[String(st)] ?? failedBy.other).add(1);
const viewFailed = new Counter('view_failed');

export const options = {
  setupTimeout: '5m',
  scenarios: {
    bidders: { executor: 'constant-vus', vus: VUS, duration: DURATION, exec: 'bid' },
    closer: { executor: 'constant-arrival-rate', rate: 1, timeUnit: '6s', duration: DURATION,
              preAllocatedVUs: 1, exec: 'close', startTime: '20s' },
  },
  thresholds: {
    // Under chaos some requests die with the node that served them; the system must stay mostly up.
    'bids_failed': ['count<500'],
    'bid_latency': ['p(95)<1500'],
  },
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

const JSON_HEADERS = { 'Content-Type': 'application/json' };
const auth = (token) => ({ headers: { ...JSON_HEADERS, Authorization: `Bearer ${token}` }, timeout: '10s' });

function post(path, body, token, tries = 5) {
  for (let i = 0; i < tries; i++) {
    const r = http.post(`${BASE}${path}`, JSON.stringify(body), token ? auth(token) : { headers: JSON_HEADERS });
    if (r.status > 0 && r.status < 500) return r;
  }
  throw new Error(`setup call ${path} kept failing`);
}

function register(prefix, i) {
  const username = `${prefix}${RUN_ID}_${i}`;
  const r = post('/api/auth/register', { username, email: `${username}@load.test`, password: 'loadtest-pass-1' });
  check(r, { registered: (x) => x.status === 200 });
  return r.json('token');
}

export function setup() {
  const admin = post('/api/auth/login', { login: 'admin', password: __ENV.ADMIN_PASSWORD || 'Admin@12345' }).json('token');
  const sellers = [0, 1, 2, 3].map((i) => register('seller', i));
  const auctions = [];
  for (let i = 0; i < AUCTIONS; i++) {
    const r = post('/api/auctions', {
      title: `Load test lot ${RUN_ID}-${i}`,
      description: 'A plain item listed by the load test to receive lots of bids.',
      category: 'COLLECTIBLES', condition: 'GOOD',
      startingPrice: 10, minIncrement: 1, durationHours: 6,
    }, sellers[i % sellers.length]);
    check(r, { listed: (x) => x.status === 200 && x.json('status') === 'ACTIVE' });
    auctions.push(r.json('id'));
  }
  const bidders = [];
  for (let i = 0; i < BIDDERS; i++) {
    const t = register('bidder', i);
    // Top up well beyond the welcome credit so funds never limit the test.
    for (let k = 0; k < 4; k++) post('/api/me/wallet/deposit', { amount: 500000 }, t);
    bidders.push(t);
  }
  return { admin, auctions, bidders, closedUpTo: 0 };
}

export function bid(data) {
  const token = data.bidders[(__VU - 1) % data.bidders.length];
  // Most traffic goes to a few hot lots so the locks are genuinely contended.
  const pick = Math.random() < 0.7 ? Math.floor(Math.random() * 5) : Math.floor(Math.random() * data.auctions.length);
  const id = data.auctions[pick];

  const view = http.get(`${BASE}/api/auctions/${id}`, auth(token));
  if (view.status !== 200) { viewFailed.add(1); failedStatus(view.status); return; }
  const lot = view.json();
  if (lot.status !== 'ACTIVE') return;

  const min = Number(lot.minNextBid);
  const amount = min + Math.floor(Math.random() * 3);
  const body = { amount };
  if (Math.random() < 0.2) body.maxAmount = amount + 5 + Math.floor(Math.random() * 20); // some proxy bidders

  const r = http.post(`${BASE}/api/auctions/${id}/bids`, JSON.stringify(body), auth(token));
  if (r.status === 200) {
    accepted.add(1);
    bidLatency.add(r.timings.duration);
    // Every bid the server acknowledged; run.sh checks each id is really in the database afterwards.
    for (const b of r.json('placed') || []) console.log(`ACK ${b.id}`);
  } else if (r.status >= 400 && r.status < 500) {
    rejected.add(1, { code: (r.json('code') || String(r.status)) });
  } else {
    failed.add(1);
    failedStatus(r.status);
  }
}

// Every few seconds the admin ends one of the quieter lots (never the five hot ones), which runs a
// full two-phase commit across the cluster while bids are still pouring in.
let next = 5;
export function close(data) {
  if (next >= data.auctions.length) return;
  const id = data.auctions[next++];
  const r = http.post(`${BASE}/api/admin/auctions/${id}/end`, '{}', auth(data.admin));
  if (r.status === 200) closes.add(1);
}

export function handleSummary(data) {
  return {
    '/results/k6-summary.json': JSON.stringify(data, null, 2),
    stdout: textSummary(data),
  };
}

function textSummary(d) {
  const m = d.metrics;
  const v = (name, key) => (m[name] && m[name].values[key] !== undefined ? m[name].values[key] : 0);
  const secs = d.state.testRunDurationMs / 1000;
  return [
    '',
    `duration           ${secs.toFixed(0)} s`,
    `bids accepted      ${v('bids_accepted', 'count')}  (${(v('bids_accepted', 'count') / secs).toFixed(1)}/s)`,
    `bids rejected      ${v('bids_rejected', 'count')}  (business rules: too low, already leading, closing)`,
    `bids failed        ${v('bids_failed', 'count')}  (5xx or no answer)`,
    `page loads failed  ${v('view_failed', 'count')}`,
    `failures by status 0:${v('failed_status_0', 'count')} 500:${v('failed_status_500', 'count')} 502:${v('failed_status_502', 'count')} 503:${v('failed_status_503', 'count')} 504:${v('failed_status_504', 'count')} other:${v('failed_status_other', 'count')}`,
    `latency p50/p95/p99 ${v('bid_latency', 'med').toFixed(0)} / ${v('bid_latency', 'p(95)').toFixed(0)} / ${v('bid_latency', 'p(99)').toFixed(0)} ms`,
    `auctions closed    ${v('auctions_closed', 'count')}`,
    `http requests      ${v('http_reqs', 'count')}  (${v('http_reqs', 'rate').toFixed(1)}/s)`,
    '',
  ].join('\n');
}
