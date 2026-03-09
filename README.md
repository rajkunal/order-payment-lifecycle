# Nova Payment Service

Production-grade payment lifecycle management service built with Java 17, Spring Boot 3, PostgreSQL, and Redis.

## Quick Start

### Prerequisites

- **Docker Desktop** (required for both running and testing)
- **Java 17** (for local development without Docker)

### Run with Docker Compose (recommended)

```bash
docker-compose up -d
```

This starts three services:

| Service | Port | Description |
|---------|------|-------------|
| `app` | 8080 | Spring Boot application |
| `postgres` | 5432 | PostgreSQL 16 |
| `redis` | 6379 | Redis 7 |

Verify it's running:
```bash
curl http://localhost:8080/actuator/health
```

### Run Locally (development)

Start infrastructure only:
```bash
docker-compose up -d postgres redis
```

Run the application:
```bash
./gradlew bootRun
```

The app connects to `localhost:5432` (PostgreSQL) and `localhost:6379` (Redis) by default. Flyway runs migrations automatically on startup.

### Stop everything

```bash
docker-compose down         # stop containers, keep data
docker-compose down -v      # stop containers and delete volumes
```

## API Documentation

- **Swagger UI**: [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html)
- **OpenAPI JSON**: [http://localhost:8080/v3/api-docs](http://localhost:8080/v3/api-docs)
- **Postman Collection**: See [`docs/nova-payment-api.postman_collection.json`](docs/nova-payment-api.postman_collection.json)

## API Endpoints

| Method | Path | Description | Idempotency-Key |
|--------|------|-------------|-----------------|
| `POST` | `/restaurants` | Create a restaurant (required before orders) | N/A |
| `GET` | `/restaurants/{id}` | Fetch restaurant by ID | N/A |
| `GET` | `/restaurants` | List restaurants (paginated) | N/A |
| `PUT` | `/restaurants/{id}` | Update restaurant | N/A |
| `DELETE` | `/restaurants/{id}` | Delete restaurant | N/A |
| `POST` | `/orders` | Create a new order | Required |
| `GET` | `/orders/{id}` | Fetch order with full payment history | N/A |
| `POST` | `/payments/authorize` | Authorize payment for an order | Required |
| `POST` | `/payments/capture` | Capture an authorized payment | Required |
| `POST` | `/payments/refund` | Refund a captured payment (partial or full) | Required |
| `GET` | `/reconciliation/daily` | Daily reconciliation report by restaurant | N/A |

All responses follow a consistent structure:
```json
{
  "success": true,
  "data": { ... },
  "error": null,
  "correlationId": "550e8400-e29b-41d4-a716-446655440000",
  "timestamp": "2024-01-15T10:30:00Z"
}
```

Error responses:
```json
{
  "success": false,
  "data": null,
  "error": { "code": "ORDER_NOT_FOUND", "message": "Order not found: <uuid>" },
  "correlationId": "550e8400-e29b-41d4-a716-446655440000",
  "timestamp": "2024-01-15T10:30:00Z"
}
```

## Running Tests

Tests use **Testcontainers** — Docker must be running. PostgreSQL and Redis containers are started automatically per test run.

```bash
# Run all tests
./gradlew test

# Run with coverage report
./gradlew test jacocoTestReport
open build/reports/jacoco/test/html/index.html

# Enforce 85% line coverage threshold (used in CI)
./gradlew check

# Run a single test class
./gradlew test --tests "com.nova.payment.PaymentLifecycleIntegrationTest"

# Run a single test method
./gradlew test --tests "*.shouldRejectDoubleCaptureAndLeaveStateUncorrupted"
```

Test report: `build/reports/tests/test/index.html`

## Monitoring

| URL | Description |
|-----|-------------|
| `/actuator/health` | Health check with details (DB, Redis) |
| `/actuator/prometheus` | Prometheus metrics endpoint |
| `/actuator/info` | Application info |

## Project Structure

```
src/main/java/com/nova/payment/
├── config/            Spring configuration (Redis, Jackson, OpenAPI, CorrelationId filter)
├── controller/        REST controllers (Order, Payment, Reconciliation, Restaurant)
├── service/           Business logic (OrderService, PaymentService, RefundService)
├── domain/            Pure domain rules (PaymentStateMachine, OrderStatus, PaymentStatus)
├── idempotency/       Bounded-context idempotency services (Order, Payment)
├── reconciliation/    Timezone-aware reconciliation engine
├── repository/        Spring Data JPA repositories
├── entity/            JPA entity classes
├── dto/               Request/response records
├── mapper/            Entity ↔ DTO mapping
├── exception/         Custom exceptions + GlobalExceptionHandler
└── util/              CorrelationIdHolder, RequestHashUtil
```

## Design Documentation

See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for detailed documentation of:
- System architecture and component design
- Database schema design with rationale for every table, index, and constraint
- Payment state machine implementation
- Concurrency strategy (optimistic locking, defense in depth)
- Idempotency design (Stripe-style, per-bounded-context)
- Reconciliation logic (event-based: captures and refunds by event date) and timezone handling
- Transaction management model
- Error classification (deterministic vs transient)
