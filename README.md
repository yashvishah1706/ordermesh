# OrderMesh — Event-Driven Distributed Platform

> A production-grade, six-service event-driven commerce platform built on Java 17, Spring Boot 3, and Apache Kafka. Implements the transactional outbox pattern, idempotent consumers, exponential-backoff retry policies, and dead-letter queues to guarantee exactly-once business semantics across a distributed order lifecycle.

---

## Architecture

```
┌────────────────────────────────────────────────────────────────────────┐
│                         API Gateway / Client                           │
└───────────────────────────────┬────────────────────────────────────────┘
                                │ REST POST /api/orders
                                ▼
┌──────────────────────────────────────────────────────────────────────────────────┐
│  ORDER SERVICE  (port 8081)                                                      │
│  ┌──────────┐   write in ONE TX   ┌───────────────┐   poll every 1s             │
│  │  Orders  │──────────────────▶  │ Outbox Table  │──────────▶ Kafka Producer   │
│  │  (PG)   │                      │  (PG)         │            (acks=all,       │
│  └──────────┘                     └───────────────┘             idempotent)     │
└───────────────────────────────────────────────────────────────────────────────────┘
         │
         │  Topics: order.created  order.confirmed  order.cancelled  order.updated
         ▼
┌─────────────────────────────────────────────────────────┐
│                    Apache Kafka                          │
│  4 consumer groups  ·  3 partitions/topic  ·  DLQs      │
└──────┬─────────┬───────────┬──────────────┬─────────────┘
       │         │           │              │
       ▼         ▼           ▼              ▼
  PAYMENT    INVENTORY  NOTIFICATION   ANALYTICS
  SERVICE    SERVICE     SERVICE        SERVICE
  :8082      :8083       :8084          :8086
       │         │           │
       │  publish│           │ (fan-out: order+payment
       │inventory│            │  +inventory+shipping)
       ▼ events  │
  SHIPPING  ◀───┘
  SERVICE
  :8085
       │
       │ shipping.events
       ▼
  (consumed by Notification + Analytics)
```

### Event Flow (Happy Path)

```
1. POST /api/orders           → Order PENDING    + outbox entry (ORDER_CREATED)
2. Outbox poller              → publishes to order.created
3. Payment Service            → processes charge  → payment.events (PAYMENT_SUCCEEDED)
4. Inventory Service          → reserves stock    → inventory.events (INVENTORY_RESERVED)
5. Shipping Service           → creates shipment  → shipping.events (ORDER_SHIPPED)
6. Notification Service       → emails/SMS at each stage
7. Analytics Service          → audit log, rolling counters
```

---

## Key Patterns

| Pattern | Where | Detail |
|---|---|---|
| **Transactional Outbox** | Order Service | Order + OutboxMessage written in one DB transaction. Poller publishes to Kafka separately. Zero message loss even if Kafka is down. |
| **Idempotent Consumers** | All downstream services | `eventId` tracked in `processed_events` table. Duplicate redeliveries silently skipped. |
| **Retry + DLQ** | Payment, Inventory, Shipping | `@RetryableTopic` — 3 attempts, exponential backoff (1s → 2s → 4s). Exhausted messages route to `.dlq` topics. |
| **Manual Acknowledgment** | All consumers | `enable-auto-commit: false` + `MANUAL_IMMEDIATE` — offset committed only after successful processing. |
| **Exactly-once Producer** | Order Outbox Publisher | `enable.idempotence=true`, `acks=all`, `max.in.flight=1` |
| **Fan-out Consumers** | Notification Service | 4 independent consumer groups subscribing across all event topics |

---

## Services

| Service | Port | DB | Consumer Group | Publishes To |
|---|---|---|---|---|
| **Order Service** | 8081 | postgres-order | — | order.* |
| **Payment Service** | 8082 | postgres-payment | `payment-consumer-group` | payment.events |
| **Inventory Service** | 8083 | postgres-order | `inventory-consumer-group` | inventory.events |
| **Notification Service** | 8084 | H2 (stateless) | 4 groups | — |
| **Shipping Service** | 8085 | postgres-shipping | `shipping-consumer-group` | shipping.events |
| **Analytics Service** | 8086 | postgres-analytics | `analytics-audit-group` | — |

---

## Quick Start

### Prerequisites
- Docker + Docker Compose
- Java 17 + Maven 3.9+
- Python 3.9+ (for event generator)

### 1 — Build & Start

```bash
git clone https://github.com/yashvishah1706/ordermesh.git
cd ordermesh

# Build all services
mvn clean package -DskipTests

# Start the full stack
docker compose up -d

# Or use the helper script
chmod +x scripts/start.sh && ./scripts/start.sh
```

### 2 — Verify Services

```bash
curl http://localhost:8081/actuator/health   # order-service
curl http://localhost:8086/api/analytics/metrics  # event counters
open http://localhost:8080                   # Kafka UI
```

### 3 — Create an Order

```bash
curl -X POST http://localhost:8081/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "customerId": "CUST-001",
    "productId":  "PROD-042",
    "quantity":   3,
    "totalAmount": "149.97"
  }'
```

### 4 — Generate 100,000 Synthetic Events

```bash
pip install requests tqdm
python scripts/generate_events.py --count 100000 --workers 20
```

Sample output:
```
🚀 OrderMesh Event Generator
   Target : 100,000 orders
   Workers: 20

Generating: 100%|████████████████| 100000/100000 [01:23<00:00, 1198 orders/s]

✅ Generation complete in 83.4s
   Throughput  : 1,198 orders/sec
   Created     : 99,847
   Confirmed   : 69,893
   Cancelled   : 9,847
   Errors      : 153

   Total Kafka events ≈ 179,587
```

---

## Integration Tests

24 tests across 6 failure modes using **Testcontainers** (real Kafka + Postgres, no mocks):

```bash
mvn test -pl order-service
```

| Failure Mode | Tests | What's Verified |
|---|---|---|
| Happy-path order workflow | 4 | Create → Confirm → Cancel → DB persistence |
| Idempotent redelivery | 4 | Duplicate eventIds skipped; no double-write |
| Service timeout + outbox retry | 4 | Async Kafka write; retry count increments; DLQ gate |
| Consumer restart recovery | 4 | Orders + outbox durable after restart; FIFO ordering |
| Dead-letter queue routing | 4 | DLQ publish succeeds; messages consumable for replay |
| Workflow recovery after partial failure | 4 | PAYMENT_FAILED → PENDING retry; per-transition outbox entries |

---

## Kafka Topics

| Topic | Partitions | Produced By | Consumed By |
|---|---|---|---|
| `order.created` | 3 | Order Service | Payment, Notification, Analytics |
| `order.confirmed` | 3 | Order Service | Payment, Notification, Analytics |
| `order.cancelled` | 3 | Order Service | Notification, Analytics |
| `order.updated` | 3 | Order Service | Analytics |
| `payment.events` | 3 | Payment Service | Inventory, Notification, Analytics |
| `inventory.events` | 3 | Inventory Service | Shipping, Notification, Analytics |
| `shipping.events` | 3 | Shipping Service | Notification, Analytics |
| `payment.events.dlq` | 1 | Kafka (auto) | Payment DLQ group |
| `inventory.events.dlq` | 1 | Kafka (auto) | Inventory DLQ group |

---

## Tech Stack

- **Java 17** · Spring Boot 3.2 · Spring Kafka 3.1
- **Apache Kafka** 7.5 (Confluent) · 3 partitions/topic
- **PostgreSQL** 15 — one DB per service (bounded context isolation)
- **Testcontainers** — real Kafka + Postgres in CI tests
- **Docker Compose** — single-command local deployment
- **Lombok** · Jackson · Spring Actuator

---

## Project Structure

```
ordermesh/
├── order-service/          ← REST API, transactional outbox, outbox poller
├── payment-service/        ← Idempotent consumer, payment processing, DLQ
├── inventory-service/      ← Stock reservation, idempotent consumer
├── notification-service/   ← Fan-out email/SMS across all event types
├── shipping-service/       ← Fulfillment tracking, shipment creation
├── analytics-service/      ← Audit log, rolling event counters, metrics API
├── scripts/
│   ├── generate_events.py  ← 100k synthetic order generator
│   └── start.sh            ← Full stack launch script
├── docker-compose.yml      ← Kafka + Postgres + all 6 services + Kafka UI
└── pom.xml                 ← Maven parent (shared deps + version management)
```

---

## Resume Highlights (for reference)

- Architected **six event-driven microservice workflows** and **four Kafka consumer groups**, processing **100,000 synthetic events** via transactional outbox publishing
- Implemented **idempotent consumers**, retry policies, and dead-letter queues, preventing duplicate updates during redelivery across distributed services
- Executed **24 integration tests** across **six failure modes**, including service timeouts, consumer restarts, and workflow recovery

---

## Author

**Yashvi Shah** · [github.com/yashvishah1706](https://github.com/yashvishah1706)
