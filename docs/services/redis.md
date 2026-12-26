# Redis

**Phase 2.** Implemented. Redis accelerates product reads, stores reservation leases, and enforces per-customer order rate limits. MySQL remains authoritative; expiry or failure in Redis never silently cancels a committed order or bypasses database stock protection.

- `RedisProductCache` caches product JSON under `flashsale:product:{id}` with a TTL and increments `flashsale.cache` hit/miss/error counters.
- `RedisReservationLease` writes `flashsale:reservation:{orderId}` on order placement and deletes it on cancellation; lease expiry is informational only.
- `RedisOrderRateLimiter` runs an atomic Lua increment-with-expiry script and returns HTTP 429 through `ApiException` when the window limit is exceeded.
- `RedisResilience` wraps Redis operations in the Resilience4j `redis` circuit breaker. Fallbacks read through to MySQL or fail open for non-critical leases/rate checks, with structured warning logs.
- Tests use the `test` profile with Redis disabled for H2-only tests; `RedisIntegrationTest` starts `redis:7.4` through Testcontainers.

**Isolated checks after starting the Compose stack:**

```bash
docker compose exec redis redis-cli PING
docker compose exec redis redis-cli SET probe ok EX 30
docker compose exec redis redis-cli TTL probe
docker compose exec redis redis-cli GET probe
curl -fsS -X POST http://localhost:8080/dev/probes/redis
```

See [Phase 2](../phase-02.md) for the full configuration and test matrix. For AWS migration, replace Docker Redis with ElastiCache for Redis or Valkey; keep endpoint and auth in the environment and preserve the database-authoritative fallback behavior.
