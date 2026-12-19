# Flash Sale System

High-traffic flash sale / limited-drop booking system. Goal: handle large spikes (10k+ RPS) with **zero overselling** and **no duplicate orders**.

## Tech stack
- Java 21, Spring Boot 3.x, Maven multi-module
- MySQL 8.4 (InnoDB, Flyway migrations with flyway-mysql), Redis 7, Kafka (KRaft), Nginx
- Docker Compose for local deployment
- Tests: JUnit 5, Testcontainers; load tests: k6

## Modules
- `common` — shared DTOs and Kafka event classes (e.g. `OrderCreatedEvent`). No Spring Boot app here.
- `sale-api` — HTTP service (port 8080). Producer to Kafka. Must stay fast: no DB writes on the buy path.
- `order-worker` — Kafka consumer, no REST controllers. Writes orders/inventory to MySQL, handles payment and compensation.

## Architecture rules (do not break these)
1. **Buy path (sale-api):** rate limit check → Redis Lua script (idempotency check + atomic stock decrement) → publish `OrderCreatedEvent` → return `202 Accepted` with orderId. Never write to MySQL on this path.
2. **Rate limiting:** two layers. Nginx per-IP (coarse). App-level per-user token bucket in Redis via a single Lua script (atomic). Return `429` with `Retry-After` header.
3. **Caching:** cache-aside for sale/product details in Redis with TTL. Stock lives in Redis as `sale:{saleId}:stock`.
4. **Idempotency:** every buy request needs an `Idempotency-Key` header. Stored in Redis (`idem:{key}`, TTL 24h) and enforced in DB by a UNIQUE constraint on `orders.idempotency_key`.
5. **Worker:** manual Kafka ack, only AFTER the DB transaction commits. Duplicate messages must be harmless (catch `DuplicateKeyException`, log, ack). Retries with backoff, then dead-letter topic `orders.DLT`. Insert orders with `JdbcTemplate`, not JPA: through JPA a duplicate surfaces as `DataIntegrityViolationException`, never `DuplicateKeyException`.
6. **Inventory in DB:** `UPDATE inventory SET available = available - 1 WHERE sale_id = ? AND available > 0`; plus `CHECK (available >= 0)`.
7. **Compensation:** on payment failure, mark order `FAILED`, increment stock back in both DB and Redis.
8. Services are stateless — all state in Redis/MySQL/Kafka, so any service can be scaled horizontally.

## Redis keys
| Key | Type | Purpose |
|---|---|---|
| `sale:{saleId}` | hash/JSON | cached sale details (TTL 10 min) |
| `sale:{saleId}:stock` | string (int) | live stock counter |
| `sale:{saleId}:buyers` | set | users who already bought (one per user) |
| `rl:user:{userId}` | hash | token bucket (tokens, last_refill) |
| `idem:{key}` | hash | idempotency record: `order_id`, `user_id`, `sale_id`, `status` (TTL 24h). `status` starts `PENDING`; order-worker sets `PAID`/`FAILED` after commit, and a replayed buy returns it |
| `order:id:seq` | string (int) | counter part of order ids, allocated on the buy path (id = seconds since 2026-01-01 × 2^20 + counter mod 2^20) |

## Conventions
- Package root: `com.flashsale.<module>`
- Config via `application.yml` + env vars (see docker-compose.yml). No secrets in code.
- MySQL specifics: `BIGINT AUTO_INCREMENT` ids, `DATETIME(6)` timestamps, utf8mb4, InnoDB. Add `com.mysql:mysql-connector-j` and `org.flywaydb:flyway-mysql`. Testcontainers: `MySQLContainer("mysql:8.4")`.
- DB changes only through Flyway migrations in `order-worker` (`db/migration/V{n}__desc.sql`).
- Every feature gets tests; concurrency-sensitive code gets a concurrent test (e.g. 1000 threads, 100 stock → exactly 100 orders).
- Keep controllers thin; logic in services.

## Commands
- Build: `mvn clean package`
- Tests: `mvn test`
- Run everything: `docker compose up -d --build`
- Scale: `docker compose up -d --scale sale-api=4 --scale order-worker=4` (Nginx re-resolves replicas itself; no restart needed)