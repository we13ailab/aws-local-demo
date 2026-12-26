# Redis cache, leases, rate limits, and resilience

**Phase 2.** Redis is wired into the application while MySQL remains the source of truth. Product reads are cached with a TTL, created orders write a reservation lease, and order creation applies a per-customer sliding rate limit. Redis failures degrade gracefully through Resilience4j circuit breakers; cache misses, expiring leases, or open breakers never mutate committed orders or bypass database stock protection.

- Product cache: `flashsale:product:{id}`, JSON value, `PRODUCT_CACHE_TTL` (default `5m`). Writes and stock adjustments evict after commit.
- Reservation lease: `flashsale:reservation:{orderId}`, `RESERVATION_TTL` (default `15m`). Lease expiry or deletion does not cancel the order.
- Order rate limit: `flashsale:rate:orders:{customerId}`, atomic Lua increment-with-expiry, `ORDER_RATE_LIMIT_MAX` (default `20`) per `ORDER_RATE_LIMIT_WINDOW` (default `1m`).
- Resilience: Resilience4j circuit breaker `redis`, configured under `resilience4j.circuitbreaker.instances.redis`. Cache reads fall back to MySQL; lease and rate-limit failures are logged and fail open so Redis is not on the correctness path.

## Start and checks

```bash
docker compose up --build -d
docker compose exec redis redis-cli PING
docker compose exec redis redis-cli --scan --pattern 'flashsale:*'
curl -fsS -X POST http://localhost:8080/dev/probes/redis
```

`/dev/probes/redis` exists only in the `local` profile and returns `{"ok":true,"ttlSeconds":...}`.

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
```

`RedisIntegrationTest` uses Redis 7.4 Testcontainers to verify cache hits/misses, TTL, invalidation, reservation-lease expiry without order cancellation, and HTTP 429 rate limiting. `RedisResilienceTest` verifies the circuit breaker opens after repeated failures and uses fallbacks.

## Configuration

| Setting | Default | Purpose |
| --- | --- | --- |
| `REDIS_ENABLED` | `true` | Enables Redis integration; tests set `false` for H2-only tests |
| `REDIS_HOST`, `REDIS_PORT` | required | Redis endpoint |
| `PRODUCT_CACHE_TTL` | `5m` | Product cache expiry |
| `RESERVATION_TTL` | `15m` | Reservation lease expiry |
| `ORDER_RATE_LIMIT_MAX` | `20` | Maximum order attempts per customer and window |
| `ORDER_RATE_LIMIT_WINDOW` | `1m` | Rate-limit window |

`local` falls back to `localhost:6379`; `dev`, `qa`, and `prod` must supply Redis endpoints through the environment. Redis 7.4 is used locally; Phase 5/9 points the same configuration at ElastiCache for Redis/Valkey.
