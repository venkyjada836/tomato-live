-- Restaurants belong to a login, so one restaurant cannot act on another's orders.
ALTER TABLE restaurants ADD COLUMN owner_user_id UUID REFERENCES app_users(id);
CREATE INDEX idx_restaurants_owner ON restaurants(owner_user_id);

-- Payment is tracked beside the order status: a new order is PLACED and unpaid.
ALTER TABLE orders ADD COLUMN payment_status VARCHAR(30) NOT NULL DEFAULT 'PENDING';
ALTER TABLE orders ADD COLUMN request_hash VARCHAR(64);
UPDATE orders o SET payment_status = 'PAID'
WHERE EXISTS (SELECT 1 FROM payments p WHERE p.order_id = o.id AND p.status = 'SUCCEEDED');
UPDATE orders SET status = 'PLACED' WHERE status = 'PAYMENT_PENDING';
ALTER TABLE orders ADD CONSTRAINT ck_orders_status CHECK
    (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED'));
CREATE INDEX idx_orders_customer_created ON orders(customer_id, created_at DESC);

-- When each status was reached. Used for ETA, support answers and delay reasons.
CREATE TABLE order_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id),
    status VARCHAR(30) NOT NULL,
    actor_role VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX idx_order_events_order ON order_events(order_id, id);
INSERT INTO order_events(order_id, status, actor_role, created_at)
SELECT id, 'PLACED', 'CUSTOMER', created_at FROM orders;
INSERT INTO order_events(order_id, status, actor_role, created_at)
SELECT id, status, 'SYSTEM', updated_at FROM orders WHERE status <> 'PLACED';

-- One row per provider event: the primary key makes webhook handling idempotent.
CREATE TABLE payment_events (
    event_id VARCHAR(255) PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id),
    amount NUMERIC(12, 2) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO payment_events(event_id, order_id, amount, received_at)
SELECT provider_event_id, order_id, amount, created_at FROM payments
WHERE provider_event_id IS NOT NULL;

-- dispatch_jobs is the outbox behind the RabbitMQ queue.
ALTER TABLE dispatch_jobs ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;
CREATE INDEX idx_dispatch_jobs_due ON dispatch_jobs(next_attempt_at) WHERE status = 'PENDING';
INSERT INTO dispatch_jobs(id, order_id)
SELECT gen_random_uuid(), o.id FROM orders o
WHERE o.status = 'READY'
  AND NOT EXISTS (SELECT 1 FROM order_assignments a WHERE a.order_id = o.id AND a.released_at IS NULL)
ON CONFLICT (order_id) DO NOTHING;

CREATE INDEX idx_offers_expiry ON rider_offers(expires_at) WHERE status = 'PENDING';
CREATE INDEX idx_assignments_active_rider ON order_assignments(rider_id) WHERE released_at IS NULL;
