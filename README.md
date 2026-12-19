# Flash Sale System

A high-traffic flash sale / limited-drop booking system, built to absorb large
traffic spikes (10k+ RPS) with **zero overselling** and **no duplicate orders**.

## Architecture

```
client ──► Nginx (per-IP rate limit) ──► sale-api ──► Kafka "orders" ──► order-worker ──► MySQL
                                            │                                  │
                                            └───────────── Redis ──────────────┘
```

**Buy path (sale-api, no MySQL access):**
1. Per-user token bucket in Redis (one Lua script) → `429` + `Retry-After` when empty.
2. One atomic Lua script: idempotency check, one-per-user check, stock decrement,
   order id allocation.
3. Publish `OrderCreatedEvent` to Kafka topic `orders` (key = saleId). If the publish
   fails, the Redis reservation is rolled back and the client gets `503`.
4. Respond `202 Accepted` with `{orderId, status: "PENDING"}`.

**Order processing (order-worker):**
1. Transaction 1: insert the order as `PENDING` and
   `UPDATE inventory SET available = available - 1 WHERE sale_id = ? AND available > 0`.
2. Charge the (mock) payment, which declines 10% of orders.
3. Transaction 2: `PAID`, or `FAILED` plus stock returned to MySQL and Redis.
4. Record the final status in the Redis idempotency record, then ack the Kafka message.

Duplicate messages are harmless: unique keys on `orders.idempotency_key` and
`(user_id, sale_id)` turn them into no-ops. Failing messages are retried with
exponential backoff (1s, 2s, 4s) and then sent to the dead-letter topic `orders.DLT`.

All services are stateless. State lives in Redis, MySQL and Kafka, so any service
can be scaled horizontally. By default Docker Compose runs **2 × sale-api** and
**2 × order-worker**.

## Modules

| Module | Description |
|---|---|
| `common` | Shared Kafka event (`OrderCreatedEvent`) and Redis key names. Plain library. |
| `sale-api` | HTTP service on port 8080: sale and order reads, admin, buy path. Kafka producer. |
| `order-worker` | Kafka consumer; owns the MySQL schema (Flyway migrations). No REST API, only actuator health on port 8081. |

## Tech stack

Java 21 · Spring Boot 3.5 · Maven (multi-module) · Lombok · MySQL 8.4 + Flyway ·
Redis 7 · Kafka (KRaft) · Nginx · Docker Compose · JUnit 5 + Testcontainers · k6

## Getting started

Requirements: JDK 21+ and Docker. Maven is not needed; use the included wrapper.

```bash
./mvnw clean test                 # all tests (Testcontainers starts MySQL, Redis, Kafka)
docker compose up -d --build      # whole stack; Nginx on http://localhost
docker compose ps                 # wait until everything is (healthy)
```

Run `docker compose` commands from the project folder, or pass
`-f /path/to/docker-compose.yml`.

### After changing something

| You changed | Run |
|---|---|
| Java code or `application*.yml` | `docker compose up -d --build sale-api` (or `order-worker`) |
| `docker-compose.yml` settings | `docker compose up -d sale-api` (no rebuild) |
| `nginx.conf` | `docker compose restart nginx` |
| Want a clean database | `docker compose down -v && docker compose up -d --build` (**deletes all data**) |

### Scaling

```bash
docker compose up -d --scale sale-api=4 --scale order-worker=4
```

Nginx re-resolves the sale-api replicas itself, so no restart is needed. More than
6 order-workers adds no throughput: the `orders` topic has 6 partitions.

## API

All requests go through Nginx on port 80.

### Create a sale (admin)

```bash
curl -X POST http://localhost/api/admin/sales -H 'Content-Type: application/json' -d '{
  "productName": "iPhone 16 Flash Deal",
  "price": 49999.00,
  "totalStock": 3,
  "startTime": "2026-12-19T09:00:00+05:30",
  "endTime":   "2026-12-20T09:00:00+05:30"
}'
```

`201 Created` with the sale and a `Location` header. **Times must include a timezone**
(`+05:30` or `Z`). Without one the request fails with `400 Failed to read request`.
Creating a sale also seeds its stock counter in Redis, which makes it buyable.

### Get a sale

`GET /api/sales/{id}` → `200` with the sale and `available` stock, or `404`.

### Buy

```bash
curl -X POST http://localhost/api/sales/1/buy \
  -H 'X-User-Id: alice' \
  -H 'Idempotency-Key: alice-order-1'
```

No body. `Idempotency-Key`: 1–64 characters from `A–Z a–z 0–9 . _ : -`
(Postman: `{{$guid}}`). `X-User-Id`: up to 64 characters.

| Response | Meaning |
|---|---|
| `202` `{orderId, status: "PENDING"}` | New order accepted |
| `200` `{orderId, status}` | Same `Idempotency-Key` again: same order, **latest status** (`PENDING`, `PAID` or `FAILED`) |
| `400` | Missing or invalid header |
| `404` `SALE_NOT_FOUND` | Unknown sale |
| `409` `ALREADY_PURCHASED` | This user already has an order for this sale (one per user) |
| `409` `SOLD_OUT` | No stock left |
| `422` `IDEMPOTENCY_KEY_REUSED` | Key already used by a different user or sale |
| `429` | Rate limited; wait `Retry-After` seconds |
| `503` `ORDER_NOT_PLACED` | Kafka unavailable; the reservation was rolled back, retry |

Errors are `application/problem+json`. A `FAILED` order gives its stock back, and the
user may buy again with a new key.

### Get an order

`GET /api/orders/{orderId}` → `200` `{id, userId, saleId, status, createdAt}`, or `404`
until the worker has stored it (usually well under a second). This is the source of
truth for the order status. The status returned by a repeated buy comes from Redis
and can briefly lag behind it.

## Rate limits

| Layer | Limit | Configure |
|---|---|---|
| Nginx, per client IP, all of `/api/` | 20 req/s, burst 40 | `nginx.conf` (`limit_req_zone`, `burst`) |
| sale-api, per `X-User-Id`, buy only | bucket of 5, refills 1 token/s | `FLASHSALE_RATELIMIT_CAPACITY`, `FLASHSALE_RATELIMIT_REFILLTOKENSPERSECOND` |

Both return `429`.

## Load testing

Before running k6 (or any load generator):

- **Turn off DEBUG logging.** `docker-compose.yml` enables a DEBUG line per buy and
  per sale read on sale-api. Delete the two `LOGGING_LEVEL_COM_FLASHSALE_SALEAPI_*`
  lines and run `docker compose up -d sale-api`.
- **Raise or bypass the Nginx per-IP limit.** All load from one machine is one IP,
  so beyond about 20 req/s most requests get `429` from Nginx. Raise `rate`/`burst`
  in `nginx.conf`, or test sale-api directly, and restart nginx.
- **Use a different `X-User-Id` per virtual user** and a unique `Idempotency-Key` per
  request. Otherwise the per-user limit and the one-per-user rule reject most requests.
- **Check correctness afterwards**:
  ```sql
  select status, count(*) from orders where sale_id = ? group by status;
  select available from inventory where sale_id = ?;
  ```
  `PAID` + `available` must equal `totalStock`. Also check that no user has two orders,
  and that the Redis counter `sale:{id}:stock` equals `available`.
- Resource limits per container are set in `docker-compose.yml`
  (sale-api and order-worker: 1 CPU, 768 MB each; HikariCP pool: 15 connections).

## Operations

### Logs

```bash
docker compose logs -f sale-api order-worker
docker compose logs nginx | grep "/api/"          # access log: every request
docker compose logs sale-api | grep "Sale created"
```

- sale-api: `INFO` "Sale created ..."; `DEBUG` "Get sale ..." and "Buy ... -> RESERVED/DUPLICATE/SOLD_OUT ...".
- order-worker: "Order ... PAID/FAILED", duplicates, payment declines, dead-letter sends.

DEBUG is controlled by `LOGGING_LEVEL_COM_FLASHSALE_SALEAPI_SALE` and
`LOGGING_LEVEL_COM_FLASHSALE_SALEAPI_BUY` on sale-api in `docker-compose.yml`.

### MySQL

```bash
docker compose exec mysql mysql -uflashsale -pflashsale flashsale
```

Or use a GUI client on `localhost:3306` (database `flashsale`, user and password
`flashsale`). If it reports "Public Key Retrieval is not allowed", set the driver
properties `allowPublicKeyRetrieval=true` and `useSSL=false`.

Tables: `sales`, `inventory`, `orders`, `flyway_schema_history`. Schema changes only
through Flyway migrations in `order-worker/src/main/resources/db/migration`.

### Redis and Kafka

```bash
docker compose exec redis redis-cli get sale:1:stock
docker compose exec redis redis-cli smembers sale:1:buyers
docker compose exec redis redis-cli hgetall idem:alice-order-1
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server localhost:9092 --topic orders.DLT --from-beginning --timeout-ms 3000
```

### Configuration

Everything is configured through `application.yml` plus environment variables (see
`docker-compose.yml`). The `docker` profile reads the datasource, Redis and Kafka
settings from the environment.

Database passwords default to development values. Override them with
`MYSQL_PASSWORD` (app user `flashsale`) and `MYSQL_ROOT_PASSWORD` (admin `root`,
not used by the apps). Both are applied only when the `mysql-data` volume is
first created.

## Known limitations

- `/api/admin/*` has no authentication, and `X-User-Id` is trusted as sent.
- The buy path does not enforce the sale's start/end time.
- Orders that reach `orders.DLT` stay `PENDING` until replayed by hand.
- If the worker crashes right after committing a `FAILED` order, the Redis stock
  return can be lost (undersell, never oversell).
- Sale details are not yet cached in Redis (cache-aside is planned).

See [`CLAUDE.md`](CLAUDE.md) for the full architecture rules, Redis key layout and
coding conventions.
