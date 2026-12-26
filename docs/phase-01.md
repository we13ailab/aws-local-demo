# Phase 0–1: run and verify

The Phase 0–1 implementation contains a Java 21 / Spring Boot 4.1.1 API, Flyway schema, Swagger UI, Docker Compose with MySQL, Redis, and Floci, and product, inventory, and order endpoints. Phase 2 added Redis product caching, reservation leases, rate limiting, and Resilience4j circuit breakers (see [Phase 2](phase-02.md) and [Redis](services/redis.md)). MySQL remains authoritative. Local integrations through Phase 7 are implemented; see the [project status](project-status.md).

Swagger/OpenAPI and Actuator metrics/Prometheus are enabled for the `local` profile. Swagger/OpenAPI remains available in `dev` and `qa`; `prod` disables it and exposes only the health endpoint. Only `local` supplies fallback database credentials; the other profiles require `JDBC_URL`, `DB_USER`, and `DB_PASSWORD`.

## Start

```bash
docker compose up --build -d
docker compose ps
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8080/v3/api-docs | jq '.paths | keys'
```

Open Swagger at `http://localhost:8080/swagger-ui.html` and the [Floci dashboard](services/floci-dashboard.md) at `http://localhost:4566/_floci/ui`.

## Product and inventory

```bash
API_URL=http://localhost:8080
product=$(curl -fsS -X POST "$API_URL/api/products" -H 'Content-Type: application/json' \
  -d '{"sku":"sale-demo-001","name":"Wireless keyboard","priceCents":2499}')
product_id=$(jq -r '.id' <<<"$product")
curl -fsS "$API_URL/api/products/$product_id" | jq
curl -fsS -X POST "$API_URL/api/inventory/$product_id/adjustments" \
  -H 'Content-Type: application/json' -d '{"delta":10}' | jq
```

Use a new SKU if you repeat the walkthrough. Negative adjustments that would take stock below zero return HTTP 409.

## Order and idempotency

```bash
order=$(curl -fsS -X POST "$API_URL/api/orders" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: sale-demo-order-001' \
  -d "{\"customerId\":\"customer-001\",\"productId\":$product_id,\"quantity\":2}")
order_id=$(jq -r '.id' <<<"$order")
curl -fsS "$API_URL/api/orders/$order_id" | jq
curl -fsS -X POST "$API_URL/api/orders" -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: sale-demo-order-001' \
  -d "{\"customerId\":\"customer-001\",\"productId\":$product_id,\"quantity\":2}" | jq
curl -fsS -X POST "$API_URL/api/orders/$order_id/cancel" | jq
```

The repeated request returns the same order ID and does not reserve stock twice. A conflicting payload with the same key returns HTTP 409. Cancelling restores the reserved stock once.

## Database and automated checks

```bash
docker compose exec mysql mysql -u app -papp -D flashsale -e 'SELECT id, status FROM orders;'
docker compose exec mysql mysql -u app -papp -D flashsale -e 'SELECT event_type, published_at FROM outbox_events;'
bash scripts/smoke-api.sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
```

`./mvnw -pl api -am verify` runs H2 API tests and MySQL Testcontainers concurrency tests; the latter require Docker and are skipped automatically if it is unavailable. The outbox rows remain unpublished until the SQS worker phase. The automated tests use H2 in MySQL compatibility mode; run the Compose checks to validate real MySQL behavior.
