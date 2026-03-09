# Architecture & Design Decisions

## System Architecture

```
┌──────────────────────────────────────────────────────────────────┐
│                         HTTP Layer                                │
│  CorrelationIdFilter → @Valid → Controller                       │
├──────────────────────────────────────────────────────────────────┤
│                     Controller Layer                              │
│  OrderController │ PaymentController │ ReconciliationController │ RestaurantController   │
│  ┌──────────────┐                                                │
│  │ Idempotency  │  Redis cache → Atomic DB reserve → Execute     │
│  │ (per module) │  OrderIdempotencyService / PaymentIdempotency  │
│  └──────────────┘                                                │
├──────────────────────────────────────────────────────────────────┤
│                      Service Layer                                │
│  OrderService  │  PaymentService  │  RefundService  │  RestaurantService  │
│  @Transactional   @Transactional    @Transactional               │
├──────────────────────────────────────────────────────────────────┤
│                      Domain Layer                                 │
│  PaymentStateMachine  │  OrderStatus  │  PaymentStatus            │
├──────────────────────────────────────────────────────────────────┤
│                   Persistence Layer                               │
│  OrderRepository │ PaymentRepository │ RefundRepository │ RestaurantRepository  │
├──────────────────────────────────────────────────────────────────┤
│                    Infrastructure                                 │
│  PostgreSQL 16  │  Redis 7                                        │
└──────────────────────────────────────────────────────────────────┘
```

### Layering Rules

1. **Controllers** accept DTOs and return `ApiResponse<T>`. JPA entities are never exposed.
2. **Services** own transaction boundaries (`@Transactional`). All business orchestration happens here.
3. **Domain** contains pure business rules with zero framework dependencies. `PaymentStateMachine` is a static utility — no Spring, no JPA.
4. **Repositories** contain only data access queries. No business logic.
5. **Idempotency** is scoped per bounded context. Order and Payment each own their own idempotency table, service, and Redis namespace.

### Why Clean/Hexagonal Architecture?

Each bounded context (Order, Payment) owns its full vertical stack: controller → service → repository → idempotency → DB table. This means extracting the Order module into a standalone microservice requires moving one column of files with zero cross-cutting changes.

---

## Database Schema Design

### Entity Relationship

```
restaurants (1) ──── (0..N) orders (1) ──── (0..1) payments (1) ──── (0..N) refunds
                                                      │
                                                version (optimistic lock)
```

### Tables

#### `restaurants`

| Column | Type | Constraint | Rationale |
|--------|------|-----------|-----------|
| `id` | VARCHAR(64) | PK | Restaurant identifier. Must exist before creating orders. |
| `name` | VARCHAR(255) | nullable | Display name. |
| `timezone` | VARCHAR(64) | NOT NULL | IANA timezone (e.g. America/New_York). Source of truth for order creation and reconciliation. |
| `created_at` / `updated_at` | TIMESTAMPTZ | NOT NULL | Audit timestamps. |

#### `orders`

| Column | Type | Constraint | Rationale |
|--------|------|-----------|-----------|
| `id` | UUID | PK, auto-generated | Distributed-friendly. No sequence contention. |
| `amount` | NUMERIC(19,4) | `CHECK (amount > 0)` | BigDecimal precision. 4 decimal places for sub-cent currencies. |
| `currency` | VARCHAR(3) | NOT NULL | ISO 4217 code. |
| `restaurant_id` | VARCHAR(64) | NOT NULL, indexed | References restaurant. Must exist in `restaurants` table. |
| `restaurant_timezone` | VARCHAR(64) | NOT NULL | Snapshot from restaurant master at order creation. Used for audit; reconciliation uses restaurant master. |
| `status` | VARCHAR(32) | CHECK IN (...) | Mirrors payment state for fast querying without joining the payments table. |

**Indexes:**
- `idx_orders_restaurant_id` — filter by restaurant
- `idx_orders_restaurant_created` — composite index for reconciliation range queries (restaurant + date range)
- `idx_orders_created_at` — time-range scans

#### `payments`

| Column | Type | Constraint | Rationale |
|--------|------|-----------|-----------|
| `order_id` | UUID | `UNIQUE`, FK → orders | One payment per order. UNIQUE constraint prevents duplicate authorization at the DB level even if application logic is bypassed. |
| `authorized_amount` | NUMERIC(19,4) | `CHECK > 0` | Amount the payment was authorized for. |
| `captured_amount` | NUMERIC(19,4) | `CHECK >= 0`, default 0 | Populated on capture. |
| `refunded_amount` | NUMERIC(19,4) | `CHECK >= 0`, default 0 | Running total of all refunds. |
| `version` | BIGINT | NOT NULL, default 0 | JPA `@Version` — optimistic locking. Prevents double-capture and concurrent refund races. |

**Constraints:**
- `chk_refunded_le_captured`: `refunded_amount <= captured_amount` — DB-level safety net preventing over-refund even if application logic has a bug.

#### `refunds`

Separate table (not a column on payments) because each refund is an auditable event with its own amount, reason, and timestamp. Partial refunds create multiple rows.

#### `order_idempotency_keys` / `payment_idempotency_keys`

Separate tables per bounded context. `payment_idempotency_keys` includes an `operation` column (AUTHORIZE/CAPTURE/REFUND) for observability.

Key design: `INSERT ... ON CONFLICT DO NOTHING` provides atomic check-and-reserve in a single SQL statement, eliminating the TOCTOU race that exists with check-then-insert.

---

## Payment State Machine

```
CREATED ──→ AUTHORIZED ──→ CAPTURED ──┬──→ PARTIALLY_REFUNDED ──→ REFUNDED
                                      └──→ REFUNDED (full refund in one step)
```

**Implementation:** `PaymentStateMachine.java` — a static `Map<OrderStatus, Set<OrderStatus>>` of allowed transitions. `validateTransition()` throws `IllegalStateException` for any transition not in the map.

**What it prevents:**
- Capturing before authorization
- Capturing twice (CAPTURED → CAPTURED is not in the map)
- Refunding before capture
- Any backwards transition (AUTHORIZED → CREATED, etc.)

---

## Concurrency Strategy

### Problem

Two simultaneous capture requests for the same order must not both succeed.

### Solution: Defense in Depth (3 layers)

**Layer 1 — State Machine:** `PaymentStateMachine.validateTransition(CAPTURED, CAPTURED)` returns false. The second request is rejected before any DB write.

**Layer 2 — Optimistic Locking:** The `payments.version` column, managed by JPA's `@Version`, prevents concurrent writes:

```
T1: reads payment (version=0, status=AUTHORIZED)
T2: reads payment (version=0, status=AUTHORIZED)
T1: UPDATE payments SET status='CAPTURED', version=1 WHERE version=0  → succeeds
T2: UPDATE payments SET status='CAPTURED', version=1 WHERE version=0  → 0 rows affected → OptimisticLockException
```

**Layer 3 — DB Constraints:** `CHECK (refunded_amount <= captured_amount)` catches any remaining edge case at the database level.

### Why not pessimistic locking (SELECT FOR UPDATE)?

Optimistic locking is preferred here because:
- Payment conflicts are rare (most orders are processed once)
- Optimistic locking avoids holding row locks during the full transaction, improving throughput under normal load
- The retry cost of a conflict is low (the client simply retries)

---

## Idempotency Design

### Per-Bounded-Context Separation

| Context | DB Table | Redis Prefix | Service |
|---------|----------|-------------|---------|
| Order | `order_idempotency_keys` | `order-idempotency:` | `OrderIdempotencyService` |
| Payment | `payment_idempotency_keys` | `payment-idempotency:` | `PaymentIdempotencyService` |

Each bounded context owns its full idempotency stack. No shared tables, no shared Redis keys.

### Flow

```
Request with Idempotency-Key header
    │
    ├─→ Redis cache check (sub-ms, no DB hit)
    │     ├─ Hit + same hash → return cached response
    │     └─ Hit + different hash → 422 IDEMPOTENCY_CONFLICT
    │
    ├─→ Atomic DB reserve: INSERT ON CONFLICT DO NOTHING
    │     ├─ Inserted (won the race) → proceed with business logic
    │     ├─ Conflict + COMPLETED → return stored response, cache in Redis
    │     ├─ Conflict + PROCESSING → 409 (another request in-flight)
    │     ├─ Conflict + FAILED → reset to PROCESSING, re-execute
    │     └─ Conflict + different hash → 422 IDEMPOTENCY_CONFLICT
    │
    └─→ Execute business logic
          ├─ Success → complete record (COMPLETED), cache in Redis
          ├─ Deterministic error → complete record with error response
          └─ Transient error → mark FAILED (allows retry)
```

### Why INSERT ON CONFLICT instead of check-then-insert?

A plain SELECT + INSERT has a TOCTOU window: two threads both read "not found", both insert, one gets a constraint violation and a 500 error. `INSERT ON CONFLICT DO NOTHING` is a single atomic statement that closes this window entirely.

### Error Classification

| Type | Examples | Idempotency Status | Replay Behavior |
|------|----------|-------------------|-----------------|
| Deterministic | Order not found, duplicate auth, refund exceeds capture | COMPLETED (with error) | Returns cached error instantly |
| Transient | Optimistic lock conflict, DB timeout | FAILED | Re-executes on retry |

Deterministic errors are cached because the same input will always produce the same error — re-executing wastes resources.

### Why both Redis and PostgreSQL?

- **Redis** — sub-ms reads for the common case (client retrying a completed request)
- **PostgreSQL** — durable source of truth. Redis keys may be evicted; the DB guarantees correctness.
- Idempotency records use `Propagation.REQUIRES_NEW` so they commit independently of the business transaction, preventing ghost keys on rollback.

---

## Transaction Management

### Model

```
Controller (no transaction)
  ├── idempotency.reserve()       ← REQUIRES_NEW (independent tx, commits immediately)
  │
  ├── service.capturePayment()    ← @Transactional (business tx T1)
  │       ├── payment UPDATE      ┐
  │       ├── order UPDATE        ├── all in T1, all-or-nothing
  │       └── exception?          ┘
  │             YES → T1 rolls back, all writes undone
  │             NO  → T1 commits, all writes visible atomically
  │
  └── idempotency.complete()      ← REQUIRES_NEW (independent tx, commits immediately)
```

### Why REQUIRES_NEW for idempotency?

If the idempotency record were in the same transaction as the business logic, a rollback would delete the record. The next retry would see "no record" and re-execute instead of returning "still processing."

---

## Reconciliation Logic

### Event-Based Design

Day N report = **settlement activity that occurred on Day N** (in the restaurant's timezone), not when orders were created.

| Metric | Filter By | Source |
|--------|-----------|--------|
| totalCaptured | `payment.capturedAt` on Day N | `payment.capturedAmount` |
| totalRefunded | `refund.createdAt` on Day N | `refund.amount` (from refunds table) |
| totalAuthorized | `payment.createdAt` on Day N | `payment.authorizedAmount` |
| netSettlement | — | totalCaptured − totalRefunded |
| orderCount | — | Count of captures on Day N |

**Why event-based?** A refund on Day 4 for an order placed on Day 1 should appear in the Day 4 report, not Day 1. Each day's report answers "what money moved on this day?"

### Timezone Handling

1. **Restaurant master** stores timezone as the source of truth. Falls back to latest order's timezone if restaurant not in master (backward compatibility).
2. The reconciliation service converts the requested `LocalDate` to start-of-day and end-of-day in the restaurant's timezone.
3. Those boundaries are converted to `OffsetDateTime` for the DB queries.

```java
ZonedDateTime startOfDay = date.atStartOfDay(zoneId);
ZonedDateTime endOfDay = date.plusDays(1).atStartOfDay(zoneId);
```

### DST Edge Cases

`ZonedDateTime` handles DST transitions correctly:
- **Spring forward** (2:00 AM → 3:00 AM): day = 23 hours
- **Fall back** (2:00 AM → 1:00 AM): day = 25 hours

The `atStartOfDay(zone)` method resolves the zone rules for the specific date, producing correct boundaries in both cases.

---

## Structured Logging

All requests are tagged with a correlation ID via `CorrelationIdFilter`:

```
2024-01-15T10:30:00.123 [http-nio-8080-exec-1] [550e8400-e29b-41d4-a716-446655440000] INFO  c.n.p.c.PaymentController - POST /payments/capture orderId=abc-123 idempotencyKey=cap-456
```

Every log line within a request shares the same `[correlationId]`, making it trivial to grep for all activity related to a single API call across controllers, services, and repositories.

Log pattern: one **entry** log (what was requested) and one **outcome** log (what happened) per endpoint. No intermediate noise.
