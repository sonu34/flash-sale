# Flash Sale System

A high-traffic flash sale / limited-drop booking system, built to absorb large
traffic spikes (10k+ RPS) with **zero overselling** and **no duplicate orders**.

> **Status:** project skeleton. The module structure, build and deployment setup
> are in place; the buy path, worker and database schema are still to be built.

## Architecture

```
client ──► Nginx (per-IP rate limit) ──► sale-api ──► Kafka ──► order-worker ──► MySQL
                                            │                        │
                                            └──────── Redis ─────────┘
```

- **sale-api** handles the buy request without touching the database: per-user
  rate limit → atomic stock reservation and idempotency check in Redis (Lua) →
  publish `OrderCreatedEvent` to Kafka → respond `202 Accepted` with an order id.
- **order-worker** consumes the events, writes orders and inventory to MySQL,
  handles payment, and on failure compensates by restoring stock in MySQL and Redis.
- Every buy request carries an `Idempotency-Key` header, enforced in Redis and by a
  unique constraint in MySQL, so retries and duplicate messages are harmless.
- All services are stateless and scale horizontally.

## Modules

| Module | Description |
|---|---|
| `common` | Shared DTOs and Kafka event classes (e.g. `OrderCreatedEvent`). Plain library. |
| `sale-api` | HTTP service on port 8080; Kafka producer. |
| `order-worker` | Kafka consumer; owns the MySQL schema (Flyway migrations). |

## Tech stack

Java 21 · Spring Boot 3.5 · Maven (multi-module) · MySQL 8.4 + Flyway · Redis 7 ·
Kafka (KRaft) · Nginx · Docker Compose · JUnit 5 + Testcontainers · k6

## Getting started

Requirements: JDK 21+ and Docker. Maven is not needed; use the included wrapper.

```bash
# Build all modules and run tests
./mvnw clean package

# Start the whole stack (MySQL, Redis, Kafka, both services, Nginx on port 80)
docker compose up -d --build

# Scale the services
docker compose up -d --scale sale-api=4 --scale order-worker=4
docker compose restart nginx
```

Database passwords default to development values; override them with the
`MYSQL_PASSWORD` and `MYSQL_ROOT_PASSWORD` environment variables.

See [`CLAUDE.md`](CLAUDE.md) for the full architecture rules, Redis key layout and
coding conventions.
