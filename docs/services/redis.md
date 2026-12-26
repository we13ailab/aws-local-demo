# Redis

**Phase 2.** A Docker Redis container is present, but the application integration is pending. It will provide product cache, reservation TTL, and rate limiting. MySQL remains authoritative; expiry in Redis must not silently cancel a committed order.

**Isolated check after the Compose stack exists:**

```bash
docker compose exec redis redis-cli PING
docker compose exec redis redis-cli SET probe ok EX 30
docker compose exec redis redis-cli TTL probe
docker compose exec redis redis-cli GET probe
```

**Planned API check:**

```bash
curl -fsS -X POST http://localhost:8080/dev/probes/redis
```
