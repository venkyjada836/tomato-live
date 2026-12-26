# Tomato Live

**Live:** https://54-66-235-195.sslip.io/docs

Order dispatch and live tracking backend. Java 21, Spring Boot, PostgreSQL, Redis, RabbitMQ.

## Run it

Everything in Docker:

```bash
cp .env.example .env      # then set JWT_SECRET (32+ characters)
docker compose --profile app up --build
```

Or only the services in Docker and the app from source:

```powershell
docker compose up -d postgres redis rabbitmq
$env:JWT_SECRET = "any-private-string-of-32-characters-or-more"
$env:EVALUATION_ENABLED = "true"
.\mvnw.cmd spring-boot:run
```

- API: `http://localhost:8080`
- OpenAPI docs: `/docs`
- Health: `/actuator/health`

## Test it

| Command | What it does |
|---|---|
| `./mvnw test` | Unit tests. Needs nothing else running. |
| `./mvnw verify` | Also runs the integration and race tests. Needs the three services. |
| `node simulator/simulate.mjs` | 200 orders and 100 moving riders against a running app (Node 18+). |

The simulator uses the public API only. It fails if an order goes to two riders or a rider goes over
capacity, and it prints how long orders waited for a rider. Set `BASE_URL` to test a deployment.

CI (`.github/workflows/ci.yml`) runs `verify` on every push.

## Test logins

Created at startup when `DEMO_PASSWORD` is set (it is in `.env.example`). Log in with `POST /api/auth/login`.

| Role | Email | Password |
|---|---|---|
| Customer | `customer@tomato.demo` | `tomato-demo-2026` |
| Restaurant | `restaurant@tomato.demo` | `tomato-demo-2026` |
| Rider | `rider@tomato.demo` | `tomato-demo-2026` |

The reply has the `token`, and `profileId`: the restaurant or rider id used in API paths. The admin login is
set with `ADMIN_EMAIL` and `ADMIN_PASSWORD` and is not published here.

## Feature status

| | Feature | Status | Where |
|---|---|---|---|
| M1 | JWT auth, four roles, validation, one error format | Done | `auth`, `security`, `common` |
| M2 | Order state machine, cancellation, idempotent create | Done | `order` |
| M3 | Rider pings in Redis GEO, offline after 60 seconds | Done | `rider` |
| M4 | Queue-driven dispatch, 30-second offers, safe in parallel | Done | `dispatch` |
| M5 | Live tracking over SSE with a changing ETA | Done | `tracking` |
| M6 | Signed, idempotent payment webhook | Done | `payment` |
| M7 | Support answers through tools, delay reasons for ops | Done. The Claude-written replies were tested against a mock provider only | `support`, `ops` |
| G1 | Integration tests for dispatch races | Done | `src/test/.../TomatoLiveIT.java` |
| G2 | Simulator: 200 orders, 100 moving riders | Done | `simulator/simulate.mjs` |
| Bonus | Batching, surge radius, rate limiting | Done | `dispatch`, `ratelimit` |

Limits: refunds are only marked, not sent; the ETA is an estimate, not a route; there is no frontend.

Simulator run on a laptop, 26 December 2026: 200 of 200 orders delivered, median 822 ms from READY to
accepted, 95th percentile 1607 ms, no order with two riders and no rider over capacity.

The same run against the live server: 200 of 200 delivered, median 1301 ms, 95th percentile 2841 ms.

How it works inside: [ARCHITECTURE.md](ARCHITECTURE.md).

## Behaviour

### Orders

`PLACED → ACCEPTED → READY → PICKED_UP → DELIVERED`

- `ACCEPTED` needs a successful payment (409 otherwise).
- Customers and the restaurant can cancel until `READY`. After that only an admin can, until pickup.
- Cancelling a paid order sets `paymentStatus` to `REFUND_PENDING`. No refund is sent anywhere.
- Repeating an `Idempotency-Key` returns the first order. Using it for a different order gives 409.

### ETA

An estimate, not a navigation route: straight-line distance × 1.3 at 25 km/h, through the restaurant when
the food is not collected yet, plus typical cooking and handover times.

## API

Send `Authorization: Bearer <token>`. Every error has the same shape:
`{timestamp, status, error, message, path, validationErrors}`.

| Route | Who |
|---|---|
| `POST /api/auth/register`, `POST /api/auth/login` | Anyone. `role` is `CUSTOMER` (default), `RESTAURANT` (needs `latitude`, `longitude`) or `RIDER` |
| `POST /api/orders` with `Idempotency-Key` | Customer |
| `GET /api/orders/{id}`, `GET /api/orders/{id}/track` | The order's customer, restaurant or rider, or an admin |
| `POST /api/orders/{id}/status` with `{"status"}` | Depends on the status |
| `POST /api/riders/{id}/location` with `{"latitude","longitude"}` or `{"lat","lng"}` | That rider |
| `GET /api/riders/{id}` | That rider: online, load, position |
| `GET /api/riders/{id}/offers`, `POST .../offers/{offerId}/accept` or `/decline` | That rider |
| `POST /api/payments/webhook` | Payment provider, signed |
| `POST /api/support/ask` with `{"question","order_id"?}` | Customer. Without an id it means the latest order |
| `GET /api/ops/delays`, `GET /api/ops/orders/{id}/delay` | Admin |
| `POST /api/eval/actors` | Test hook, only with `EVALUATION_ENABLED=true` |

Create an order:

```json
{"restaurantId": "…", "total": 250.00, "deliveryLatitude": 12.97, "deliveryLongitude": 77.59}
```

### Live tracking

`GET /api/orders/{id}/track` is a Server-Sent Events stream. It sends an event at once, then on every rider
ping and status change, and closes when the order is delivered or cancelled. Browsers' `EventSource` cannot
set headers, so this route also accepts `?access_token=<token>`.

```
event:tracking
data:{"orderId":"…","status":"PICKED_UP","rider":{"id":"…","lat":12.97,"lng":77.59,"seen_at":"…"},"eta_minutes":7,"eta_seconds":402,…}
```

### AI support

Answers are built from three tools that read the database: order status, live tracking and delay reason.
With `ANTHROPIC_API_KEY` set, Claude calls the tools and writes the reply. Without a key, or if the call
fails, fixed wording is used over the same tools (`"source": "rules"`).

`status` and `delay_reason` in the response always come from the database. A model reply that claims a
different status is thrown away. That check matches common phrasings, so it is a safeguard, not a proof.

Delay reasons: `AWAITING_PAYMENT`, `RESTAURANT_SLOW_TO_ACCEPT`, `KITCHEN_SLOW`, `NO_RIDER_AVAILABLE`,
`RIDER_SLOW_TO_PICK_UP`, `SLOW_IN_TRANSIT`, `RIDER_OFFLINE`, `CANCELLED`, `NONE`.

## Deploy

On a fresh Ubuntu 24.04 server with ports 80 and 443 open:

```bash
curl -fsSL https://raw.githubusercontent.com/venkyjada836/tomato-live/main/deploy/setup.sh | sudo bash
```

It installs Docker, creates private secrets on the server, starts all services with HTTPS, and prints the live
link. Everything restarts by itself after a crash or reboot. Run it again to deploy the newest version.

## Configuration

| Variable | Default | Notes |
|---|---|---|
| `JWT_SECRET` | none, required | 32+ characters |
| `EVALUATION_ENABLED` | `false` | **Set to `true` on the deployment the automated tests use** |
| `PAYMENT_WEBHOOK_SECRET` | `whsec_aiopen_r2_test` | The value the tests sign with. Use a private one for real payments |
| `PORT` | `8080` | |
| `DATABASE_URL` | local compose | Must start with `jdbc:postgresql://` |
| `DB_USERNAME`, `DB_PASSWORD`, `DB_POOL_SIZE` | local compose, 20 | |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`, `REDIS_SSL` | local compose | |
| `RABBITMQ_HOST`, `_PORT`, `_USERNAME`, `_PASSWORD`, `_VHOST`, `_SSL` | local compose | |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | none | Creates the first admin at startup |
| `DEMO_PASSWORD` | none | Creates the test logins above |
| `ANTHROPIC_API_KEY`, `AI_MODEL` | none, `claude-haiku-5-5` | AI-written support answers |
| `RATE_LIMIT_PER_MINUTE`, `RATE_LIMIT_AUTH_PER_MINUTE` | 3000, 120 | Per user (or IP when signed out); login and registration per IP |
| `DISPATCH_RADIUS_KM`, `DISPATCH_MAX_RADIUS_KM`, `DISPATCH_OFFER_TIMEOUT_SECONDS` | 5, 8, 30 | |

Do not commit `.env` files or secrets.

## AI usage log

| Date | Tool | Used for | Checked by |
|---|---|---|---|
| 26 Dec 2026 | Claude | Reviewed the existing Spring Boot project against the brief. Rewrote dispatch, offers, order rules, payments, tracking and error handling. Added delay reasons, support tools, rate limiting, migration V3, tests, simulator, Docker, CI and docs | `mvnw verify` (29 tests) and the simulator, both run locally by the author |
| 26 Dec 2026 | Claude | Fixed startup on machines set to the `Asia/Calcutta` time zone | `mvnw verify` |
