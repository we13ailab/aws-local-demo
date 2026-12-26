# AWS local demo

Java 21 and Spring Boot 4.1.1 flash-sale platform using Spring Data JPA, MySQL, Redis, and AWS services emulated with Floci.

Start with the [phase plan](docs/README.md) and the mandatory [technical requirements](docs/tech-requirements.md). They link individual service guides, isolated check commands, the `dev`/`qa`/`prod` environment plan, and the [migration to AWS](docs/migration-to-aws.md) runbook.

## Current implementation

Phases 0–6 are implemented for the local workflow. The application provides a Spring Boot API, Spring Data JPA entities and repositories, Flyway schema, MySQL and Redis containers, Floci, Swagger UI, and product, inventory, and order endpoints. Order creation reserves stock in a declarative `@Transactional` service, uses an idempotency key, and writes an `order.placed` outbox row in the same MySQL transaction. The application enables virtual threads and uses `@Async` only for non-critical post-commit audit logging. Redis provides product caching, reservation leases, and order rate limiting behind Resilience4j circuit breakers; MySQL remains authoritative.

Phase 3 adds outbox publishing to SQS `order-work`, an order worker that confirms `PLACED` orders with pessimistic locking and idempotent worker receipts, a dead-letter queue, probes, and DLQ redrive. Phase 4 adds SNS `order.status.changed` fanout to independent timeline and notification queues, a DynamoDB order timeline projection, SES status emails, and S3 invoice JSON with short-lived presigned URLs. Phase 5 provisions Floci RDS and platform security services. Phase 6 expires stale reservations through EventBridge and protects order APIs with Cognito JWT validation and customer ownership checks. Local CloudWatch Logs probes and AWS SDK v2 circuit breakers are included.

An interactive local dashboard is served at `http://localhost:8080/dashboard`. It shows MySQL counts, live SQS queues, SNS subscriptions, DynamoDB timeline items, S3 objects, captured SES emails, a behind-the-scenes activity feed, manual worker triggers, service probes, and a one-click order journey. A Postman collection and environment are in [`postman/`](postman/); order API requests require a Cognito access token and matching customer ID.

The local Floci EKS deployment also includes Grafana at `http://localhost:3000`, with Prometheus metrics, Loki logs, and Tempo traces for the API and worker. See the [observability guide](docs/services/observability.md) for dashboards and setup.

## Start and check

Start the full local stack (MySQL, Redis, Floci, and the API):

```bash
docker compose up --build -d
docker compose ps
```

| What | URL |
| --- | --- |
| Local dashboard | http://localhost:8080/dashboard |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| OpenAPI document | http://localhost:8080/v3/api-docs |
| Health check | http://localhost:8080/actuator/health |
| Floci console | http://localhost:4566/_floci/ui |

The Floci console starts on demand and needs Docker socket access. The local dashboards are intended for local inspection; CLI and HTTP checks remain reproducible.

Check the API and run the smoke flow:

```bash
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8080/v3/api-docs | jq -r '.openapi, (.paths | length)'
curl -fsS -o /dev/null -w "dashboard HTTP %{http_code}\n" http://localhost:8080/dashboard
curl -fsS -o /dev/null -w "swagger HTTP %{http_code}\n" http://localhost:8080/swagger-ui.html
bash scripts/smoke-api.sh
```

Run the one-click order journey from the dashboard, or via API:

```bash
curl -fsS -X POST http://localhost:8080/dev/dashboard/journey \
  -H 'Content-Type: application/json' \
  -d '{"customerId":"demo","productName":"Demo product","priceCents":1999,"quantity":2}' | jq '{ok, durationMs, order, timeline, invoiceUrl, emails}'
```

Useful operations:

```bash
docker compose logs -f api
docker compose down
```

The interactive dashboard and `/dev/**` endpoints are mapped only when the `local` profile is active.

## Profiles and safety defaults

- `local` supplies demo database defaults, enables Swagger/OpenAPI, exposes `health,info,metrics,prometheus`, maps `/dev/**` diagnostics and the `/dashboard` UI, defaults to Floci at `http://localhost:4566`, and provisions local AWS resources on startup.
- `dev` and `qa` inherit required `JDBC_URL`, `DB_USER`, `DB_PASSWORD`, `COGNITO_USER_POOL_ID`, and `COGNITO_APP_CLIENT_ID` environment variables, use the AWS SDK default credential/endpoint chain, enable Swagger/OpenAPI, and expose only `health,info`.
- `prod` also requires explicit database and Cognito configuration, uses the AWS SDK default credential/endpoint chain, disables Swagger/OpenAPI and Prometheus metrics, exposes only the health endpoint, and does not map `/dev/**` or `/dashboard`.

No database credentials are baked into the shared configuration outside the `local` profile. Local demo credentials in `compose.yaml` are for development only.

## Tests

Run tests locally with Java 21 and the Maven wrapper:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
```

The test suite includes H2-backed API/error-contract, reservation expiry, and OpenAPI/Postman contract tests; Redis integration tests; MySQL 8.4 Testcontainers concurrency tests for idempotency, oversell prevention, and concurrent cancellation; and Floci Testcontainers tests for Phases 3–6, including RDS migrations, Cognito JWT ownership, EventBridge expiry, and CloudWatch Logs. Container tests require Docker and are skipped automatically when Docker is unavailable.
