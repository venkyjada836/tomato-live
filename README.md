# Tomato Live — Order Dispatch and Tracking Backend

Spring Boot 4 / Java 21 backend for customer orders, payment webhooks, rider dispatch, and live tracking.

## Requirements

- Java 21
- Docker Desktop with Compose
- Git (for source control)

## Run locally

1. Start PostgreSQL, Redis, and RabbitMQ:

   ```powershell
   docker compose up -d
   ```

2. Set the required JWT secret in PowerShell (keep it out of source control):

   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot"
   $env:Path = "$env:JAVA_HOME\bin;$env:Path"
   $env:JWT_SECRET = [Environment]::GetEnvironmentVariable("JWT_SECRET", "User")
   ```

3. Run the tests and application:

   ```powershell
   .\mvnw.cmd clean test
   .\mvnw.cmd spring-boot:run
   ```

The API listens on `http://localhost:8080`. OpenAPI UI is at `/docs`; health is at `/actuator/health`.

## Infrastructure configuration

The defaults match `compose.yaml`. For deployment, set environment variables rather than changing source:

| Variable | Purpose |
|---|---|
| `DATABASE_URL` | JDBC PostgreSQL URL |
| `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL credentials |
| `REDIS_HOST`, `REDIS_PORT` | Redis connection |
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | RabbitMQ connection |
| `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD` | RabbitMQ credentials |
| `JWT_SECRET` | Strong private JWT signing secret |
| `PAYMENT_WEBHOOK_SECRET` | Payment provider webhook signing secret |
| `EVALUATION_ENABLED` | Set `false` in production to disable evaluation actor creation |

Do not commit `.env` files, credentials, JWT secrets, or payment webhook secrets.

## Main API routes

- `POST /api/auth/register`
- `POST /api/auth/login`
- `POST /api/orders` — requires `Idempotency-Key`
- `GET /api/orders/{orderId}`
- `POST /api/orders/{orderId}/status`
- `GET /api/orders/{orderId}/track` — Server-Sent Events
- `POST /api/payments/webhook` — HMAC-SHA256 signed webhook
- `POST /api/support/ask`
- `POST /api/eval/actors` — evaluation-only; disable outside evaluation

## Dispatch and tracking behavior

- Rider location is stored in Redis GEO.
- Dispatch eligibility uses the 5 km search radius and a 60-second rider freshness window.
- Rider offers expire after 30 seconds; the expiry scheduler marks them expired and attempts dispatch to another eligible rider.
- Tracking emits updates every five seconds.
- Tracking ETA is an estimate based on the latest rider GPS coordinate, an approximate road-distance multiplier, and an assumed average speed of 25 km/h. It is not a navigation-provider ETA and should be treated as indicative.

## Support endpoint status

`/api/support/ask` currently performs an authenticated, customer-owned order lookup and returns a deterministic explanation derived from the stored order status. It does **not** yet integrate an external LLM or perform model-driven tool calling. Configure and implement an approved AI provider before describing this endpoint as an AI-powered assistant.

## Test coverage added in this revision

- Webhook signature accepts a valid current HMAC.
- Webhook signature rejects forged signatures.
- Webhook signature rejects timestamps outside the 300-second tolerance.
- ETA calculator handles normal, nearby, missing, and invalid coordinates.

Run with `.\mvnw.cmd clean test`.

## Deployment notes

The application requires reachable PostgreSQL, Redis, and RabbitMQ services. Configure all connection variables and secrets in the hosting provider's environment settings. The service must be deployed with a public HTTPS URL for external evaluation. The local Compose file is for development and is not itself a public deployment.
