# Architecture

One Spring Boot application with one package per module. Several instances can run side by side, because
coordination is in PostgreSQL row locks, RabbitMQ and Redis, not in memory.

## Diagram

```mermaid
flowchart LR
    C[Customer] -->|create order| API[Order API]
    R[Restaurant] -->|ACCEPTED, READY| API
    PP[Payment provider] -->|signed webhook| PAY[Payments]
    API --> PG[(PostgreSQL)]
    PAY --> PG
    API -->|after commit| MQ[[RabbitMQ]]
    S[Scheduler: expired offers, retries] --> MQ
    PG --- S
    MQ --> W[Dispatch workers]
    W -->|nearest online riders| RD[(Redis GEO)]
    W -->|30-second offer| PG
    RI[Rider] -->|ping every 5 s| LOC[Location ingestion]
    LOC --> RD
    RI -->|accept or decline| OF[Offers API]
    OF --> PG
    LOC -->|moved| PS{{Redis pub/sub}}
    API -->|status changed| PS
    OF -->|rider assigned| PS
    PS --> HUB[Tracking hub]
    HUB -->|SSE| C
```

## Life of an order

1. The customer creates it. It is `PLACED` and unpaid.
2. The signed webhook marks it paid. Only then can the restaurant accept it.
3. `READY` writes a `dispatch_jobs` row in the same transaction. After the commit, the order id goes to RabbitMQ.
4. A worker offers the order to the nearest free rider within 5 km, for 30 seconds.
5. Accepting creates the assignment. A decline moves the order on at once, a timeout within about a second.
6. Every ping and status change goes through Redis pub/sub to the customer's open stream.

## Data model

```mermaid
erDiagram
    app_users ||--o| riders : "is"
    app_users ||--o{ restaurants : owns
    app_users ||--o{ orders : places
    restaurants ||--o{ orders : receives
    orders ||--o{ order_events : "timeline"
    orders ||--o| payments : "paid by"
    orders ||--o{ payment_events : "webhook deliveries"
    orders ||--o| dispatch_jobs : "waits in"
    orders ||--o{ rider_offers : "offered through"
    riders ||--o{ rider_offers : gets
    orders ||--o{ order_assignments : "assigned through"
    riders ||--o{ order_assignments : carries
```

The database enforces the important rules itself:

| Rule | Constraint |
|---|---|
| One order per idempotency key | Unique `(customer_id, idempotency_key)` |
| A webhook event counts once | Primary key `payment_events.event_id` |
| One payment per order | Unique `payments.order_id` |
| One open offer per order | Unique index on `rider_offers(order_id)` where `status = 'PENDING'` |
| One active rider per order | Unique index on `order_assignments(order_id)` where `released_at IS NULL` |

Redis holds only what can be rebuilt from new pings:

| Key | Type | Holds |
|---|---|---|
| `riders:locations` | GEO | Latest position of each rider |
| `riders:last_seen` | Sorted set | Time of the last ping. Older than 60 seconds means offline |
| `tracking:updates` | Pub/sub | Rider moves and order changes |
| `ratelimit:*` | Counter | Requests per caller per minute |

## Why no order gets two riders

- Dispatch, accept and cancel lock the order row first, then the rider row, then the offer row. The shared
  sequence prevents deadlocks.
- A rider's load is counted after their row is locked, so parallel accepts cannot pass capacity. Open offers
  count too, so a rider is never offered more than they can take.
- Offers expire in a single `UPDATE ... WHERE status = 'PENDING'`, so an accepted offer cannot expire.
- The unique indexes above are the second line of defence.

The race tests in `TomatoLiveIT` cover this. During development they were also run with the order lock and
the rider lock removed, and they failed, which shows they detect the problem.

## Choosing a rider

Online riders with room, not asked about this order in the last 60 seconds, nearest first.

- **Batching:** a rider still waiting to collect from the same restaurant, with a drop-off within about
  1.5 km, is treated as 0.5 km closer.
- **Surge:** when more orders wait in an area than riders are free, the radius grows from 5 km up to 8 km.
- With no free rider, the job is tried again every few seconds.

## AI support

Support answers get facts only from three tools: `get_order_status`, `get_live_tracking` and
`get_delay_reason`. The server fixes the order id after an ownership check, so a question cannot reach another
customer's order. `status` and `delay_reason` in the reply are read from the database, and a model answer that
claims another status is dropped for a rule-based one.

## Trade-offs

| Choice | Gained | Given up |
|---|---|---|
| Row locks instead of a Redis lock | Lock and data commit together; no lock can expire halfway | Dispatch throughput depends on PostgreSQL. 50,000 orders a day is under one a second on average |
| Job row as well as a queue message | No order is lost if RabbitMQ is down | One more table and a scheduler |
| One offer at a time | Simple and fair; no two riders race for one order | An ignored offer costs 30 seconds |
| Pings only in Redis | No database write per ping | No location history; after a Redis restart, riders reappear on their next ping |
| SSE instead of WebSocket | Plain HTTP, simple to test | One direction only, which is all tracking needs |
| Straight-line ETA | No map provider needed | Less accurate than a routing service |
| One deployable | Simple to run and test | Modules cannot be scaled separately |
