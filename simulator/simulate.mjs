#!/usr/bin/env node
// Simulates a busy hour: 200 orders and 100 moving riders, over the public API only.
// Needs Node 18+ and a server running with EVALUATION_ENABLED=true.
//
//   node simulator/simulate.mjs
//   BASE_URL=https://my-app.example.com ORDERS=50 RIDERS=20 node simulator/simulate.mjs
import { createHmac, randomUUID } from 'node:crypto';

const env = (name, fallback) => process.env[name] ?? fallback;
const BASE = env('BASE_URL', 'http://localhost:8080').replace(/\/$/, '');
const SECRET = env('PAYMENT_WEBHOOK_SECRET', 'whsec_aiopen_r2_test');
const ORDERS = +env('ORDERS', 200);
const RIDERS = +env('RIDERS', 100);
const RESTAURANTS = +env('RESTAURANTS', 5);
const CAPACITY = +env('CAPACITY', 2);
const SPEEDUP = +env('SPEEDUP', 15); // riders move this many times faster than 25 km/h
const PING_MS = +env('PING_MS', 5000);
const ORDER_WINDOW_MS = +env('ORDER_WINDOW_MS', 30000); // orders are spread over this long
const TIMEOUT_MS = +env('TIMEOUT_MS', 600000);
const TRACKED = +env('TRACKED', 20); // customers who open the live stream
const CENTER = { lat: 12.9716, lng: 77.5946 };

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const near = (point, km) => ({
  lat: point.lat + ((Math.random() - 0.5) * 2 * km) / 111,
  lng: point.lng + ((Math.random() - 0.5) * 2 * km) / (111 * Math.cos((point.lat * Math.PI) / 180)),
});
const distanceKm = (a, b) => Math.hypot(
  (a.lat - b.lat) * 111, (a.lng - b.lng) * 111 * Math.cos((a.lat * Math.PI) / 180));

async function api(method, path, { token, body, headers } = {}) {
  const response = await fetch(BASE + path, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token && { Authorization: `Bearer ${token}` }),
      ...headers,
    },
    body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body),
  });
  const data = await response.json().catch(() => ({}));
  return { ok: response.ok, status: response.status, data };
}

async function must(call) {
  const reply = await call;
  if (!reply.ok) throw new Error(`HTTP ${reply.status}: ${JSON.stringify(reply.data)}`);
  return reply.data;
}

const orders = new Map(); // id -> { customer, restaurant, dropoff, readyAt, riders, status }
const pickupMs = [];
const problems = [];
let events = 0;
let movingEvents = 0;

async function pay(orderId, total) {
  const body = JSON.stringify({
    id: randomUUID(), type: 'payment.succeeded', data: { order_id: orderId, amount: total },
  });
  const t = Math.floor(Date.now() / 1000);
  const v1 = createHmac('sha256', SECRET).update(`${t}.${body}`).digest('hex');
  await must(api('POST', '/api/payments/webhook', {
    body, headers: { 'X-Signature': `t=${t},v1=${v1}` },
  }));
}

async function track(orderId, token) {
  const response = await fetch(`${BASE}/api/orders/${orderId}/track`, {
    headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
  });
  const decoder = new TextDecoder();
  let buffer = '';
  for await (const chunk of response.body) {
    buffer += decoder.decode(chunk, { stream: true });
    const lines = buffer.split('\n');
    buffer = lines.pop();
    for (const line of lines.filter((l) => l.startsWith('data:'))) {
      events += 1;
      if (JSON.parse(line.slice(5)).rider) movingEvents += 1;
    }
  }
}

async function runOrder(index, customer, restaurant) {
  await sleep(Math.random() * ORDER_WINDOW_MS);
  const dropoff = near(restaurant.at, 2.5);
  const total = 100 + index;
  const order = await must(api('POST', '/api/orders', {
    token: customer.token,
    headers: { 'Idempotency-Key': randomUUID() },
    body: {
      restaurantId: restaurant.id, total,
      deliveryLatitude: dropoff.lat, deliveryLongitude: dropoff.lng,
    },
  }));
  orders.set(order.id, { restaurant, dropoff, riders: [], status: 'PLACED' });
  if (index < TRACKED) track(order.id, customer.token).catch(() => {});
  await pay(order.id, total);
  for (const status of ['ACCEPTED', 'READY']) {
    if (status === 'READY') orders.get(order.id).readyAt = Date.now();
    await must(api('POST', `/api/orders/${order.id}/status`, {
      token: restaurant.token, body: { status },
    }));
  }
}

async function runRider(rider, isDone) {
  let at = near(CENTER, 3);
  let wander = near(CENTER, 3);
  const jobs = [];
  let lastPing = 0;
  let lastMove = Date.now();
  await sleep(Math.random() * 1000);

  while (!isDone()) {
    // Move towards the current stop; with no job, wander around the centre.
    const job = jobs[0];
    const target = job ? (job.picked ? job.order.dropoff : job.order.restaurant.at) : wander;
    const now = Date.now();
    const step = (25 / 3600) * SPEEDUP * ((now - lastMove) / 1000);
    lastMove = now;
    const left = distanceKm(at, target);
    at = left <= step ? target : {
      lat: at.lat + ((target.lat - at.lat) * step) / left,
      lng: at.lng + ((target.lng - at.lng) * step) / left,
    };
    if (left <= step) {
      if (!job) {
        wander = near(CENTER, 3);
      } else {
        const status = job.picked ? 'DELIVERED' : 'PICKED_UP';
        await must(api('POST', `/api/orders/${job.id}/status`, { token: rider.token, body: { status } }));
        job.order.status = status;
        if (job.picked) jobs.shift();
        else {
          job.picked = true;
          // Collect every order waiting at this restaurant before leaving.
          const waiting = jobs.findIndex((j) => !j.picked && j.order.restaurant === job.order.restaurant);
          if (waiting > 0) jobs.unshift(jobs.splice(waiting, 1)[0]);
        }
      }
    }
    if (now - lastPing >= PING_MS) {
      lastPing = now;
      await must(api('POST', `/api/riders/${rider.id}/location`, {
        token: rider.token, body: { latitude: at.lat, longitude: at.lng },
      }));
    }

    const { offers } = await must(api('GET', `/api/riders/${rider.id}/offers`, { token: rider.token }));
    for (const offer of offers) {
      if (Math.random() < 0.05) {
        await api('POST', `/api/riders/${rider.id}/offers/${offer.offer_id}/decline`, { token: rider.token });
        continue;
      }
      const reply = await api('POST', `/api/riders/${rider.id}/offers/${offer.offer_id}/accept`, { token: rider.token });
      if (!reply.ok) continue;
      const order = orders.get(offer.order_id);
      if (!order) continue;
      pickupMs.push(Date.now() - order.readyAt);
      order.riders.push(rider.id);
      order.status = 'ASSIGNED';
      jobs.push({ id: offer.order_id, order, picked: false });
      if (order.riders.length > 1) problems.push(`Order ${offer.order_id} was given to two riders`);
      if (jobs.length > CAPACITY) problems.push(`Rider ${rider.id} holds ${jobs.length} orders`);
    }
    await sleep(1000);
  }
}

const started = Date.now();
const riders = (await must(api('POST', '/api/eval/actors', {
  body: { riders: RIDERS, restaurants: 0, customers: 0, near: CENTER, rider_capacity: CAPACITY },
}))).riders;
const customers = (await must(api('POST', '/api/eval/actors', {
  body: { riders: 0, restaurants: 0, customers: ORDERS, near: CENTER },
}))).customers;
const restaurants = [];
for (let i = 0; i < RESTAURANTS; i += 1) {
  const at = near(CENTER, 2);
  const made = await must(api('POST', '/api/eval/actors', {
    body: { riders: 0, restaurants: 1, customers: 0, near: at },
  }));
  restaurants.push({ ...made.restaurants[0], at });
}
console.log(`${RIDERS} riders, ${RESTAURANTS} restaurants, ${ORDERS} orders against ${BASE}`);

const delivered = () => [...orders.values()].filter((o) => o.status === 'DELIVERED').length;
let failed = 0;
const isDone = () => delivered() + failed >= ORDERS || Date.now() - started > TIMEOUT_MS;
const progress = setInterval(() => {
  const count = (status) => [...orders.values()].filter((o) => o.status === status).length;
  console.log(`${Math.round((Date.now() - started) / 1000)}s  created ${orders.size}  `
    + `assigned ${count('ASSIGNED')}  on the way ${count('PICKED_UP')}  delivered ${delivered()}`);
}, 10000);

await Promise.all([
  ...riders.map((rider) => runRider(rider, isDone).catch((e) => problems.push(`Rider stopped: ${e.message}`))),
  ...customers.map((customer, i) => runOrder(i, customer, restaurants[i % RESTAURANTS])
    .catch((e) => { failed += 1; problems.push(`Order failed: ${e.message}`); })),
]);
clearInterval(progress);

pickupMs.sort((a, b) => a - b);
const percentile = (p) => pickupMs[Math.min(pickupMs.length - 1, Math.floor(pickupMs.length * p))];
console.log(`\nDelivered ${delivered()}/${ORDERS} in ${Math.round((Date.now() - started) / 1000)}s`);
console.log(`READY to accepted: median ${percentile(0.5)} ms, p95 ${percentile(0.95)} ms`);
console.log(`Live tracking: ${events} events on ${Math.min(TRACKED, ORDERS)} streams, ${movingEvents} with a rider position`);
console.log(problems.length ? `PROBLEMS:\n${problems.join('\n')}` : 'No order had two riders and no rider went over capacity.');
process.exit(problems.length || delivered() < ORDERS ? 1 : 0);
