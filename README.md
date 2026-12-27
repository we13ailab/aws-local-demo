# AWS local demo

Java 21 and Spring Boot 4.1.1 flash-sale platform using Spring Data JPA, MySQL, Redis, and AWS services emulated with Floci.

Start with the [phase plan](docs/README.md) and the mandatory [technical requirements](docs/tech-requirements.md). They link individual service guides, isolated check commands, the `dev`/`qa`/`prod` environment plan, and the [migration to AWS](docs/migration-to-aws.md) runbook.

## Current implementation

Phases 0–8 are implemented for the local workflow. The application provides a Spring Boot API, Spring Data JPA entities and repositories, Flyway schema, MySQL and Redis containers, Floci, Swagger UI, and product, inventory, and order endpoints. Order creation reserves stock in a declarative `@Transactional` service, uses an idempotency key, and writes an `order.placed` outbox row in the same MySQL transaction. The application enables virtual threads and uses `@Async` only for non-critical post-commit audit logging. Redis provides product caching, reservation leases, and order rate limiting behind Resilience4j circuit breakers; MySQL remains authoritative.

Checkout policy is configurable: the standard policy supports ordinary commerce, while the local profile runs the flash-sale example with a configurable campaign window and per-order quantity limit. See the [reusable commerce design](docs/architecture/reusable-commerce.md). The current order model still accepts one product per order.

Phase 3 adds outbox publishing to SQS `order-work`, an order worker that confirms `PLACED` orders with pessimistic locking and idempotent worker receipts, a dead-letter queue, probes, and DLQ redrive. Phase 4 adds SNS `order.status.changed` fanout to independent timeline and notification queues, a DynamoDB order timeline projection, SES status emails, and S3 invoice JSON with short-lived presigned URLs. Phase 5 provisions Floci RDS and platform security services. Phase 6 expires stale reservations through EventBridge and protects order APIs with Cognito JWT validation and customer ownership checks. Local CloudWatch Logs probes and AWS SDK v2 circuit breakers are included.

An interactive local dashboard is served at `http://localhost:8080/dashboard`. It shows MySQL counts, live SQS queues, SNS subscriptions, DynamoDB timeline items, S3 objects, captured SES emails, a behind-the-scenes activity feed, manual worker triggers, service probes, and a one-click order journey. A Postman collection and environment are in [`postman/`](postman/); order API requests require a Cognito access token and matching customer ID.

The local Floci EKS deployment also includes Grafana at `http://localhost:3000`, with Prometheus metrics, Loki logs, and Tempo traces for the API and worker. See the [observability guide](docs/services/observability.md) for dashboards and setup.

## Screenshots

Captured from the local Floci EKS lab with sample orders and telemetry.

### Local dashboard

![FlashSale dark theme showing service cards, the order pipeline, and live activity](docs/screenshots/local-dashboard-dark.png)

[View the light theme](docs/screenshots/local-dashboard-light.png)

### Order journey

Run **Order Journey** from the sidebar. When it completes, the **Invoice & captured email** panel shows the SES email and an **Open presigned invoice** button for the S3 JSON. Use the **Amazon SES** and **S3** sidebar views to browse captured messages and invoice objects separately.

![Completed demo order journey with status, timeline, email, and invoice](docs/screenshots/order-journey.png)

### ECR, EKS, and Helm

![Local deployment view showing the ECR image, active EKS cluster, and Helm workload readiness](docs/screenshots/eks-deployment.png)

### Grafana

![Grafana Business Outcomes dashboard showing order, worker, outbox, and cache metrics](docs/screenshots/grafana-business.png)

[Service Operations](docs/screenshots/grafana-services.png) · [Logs & Traces dashboard](docs/screenshots/grafana-logs-traces.png)

## Architecture

- [High-Level Design](docs/architecture/hld.md) covers the runtime, each AWS-compatible service, deployment, and observability.
- [Low-Level Design](docs/architecture/lld.md) covers application components, HTTP contracts, checkout, fulfillment, cancellation, and expiry.

Both documents include rendered diagrams and editable C4-PlantUML or standard PlantUML sources.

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

Check the running API:

```bash
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8080/v3/api-docs | jq -r '.openapi, (.paths | length)'
curl -fsS -o /dev/null -w "dashboard HTTP %{http_code}\n" http://localhost:8080/dashboard
curl -fsS -o /dev/null -w "swagger HTTP %{http_code}\n" http://localhost:8080/swagger-ui.html
```

For automated checkout and fulfillment, use the [Phase 8 local end-to-end check](#phase-8-local-end-to-end-check).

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

## Phase 8 local end-to-end check

From a clean checkout, run the complete journey with Docker Compose v2.24.4 or later, Bash, curl, and jq. The script uses a local Compose override to assign temporary ports. [Docker Compose override documentation](https://docs.docker.com/reference/compose-file/merge/)

```bash
bash scripts/verify-local-journey.sh
```

The command builds the API and starts a temporary Compose project with MySQL, Redis, and Floci. It creates two Cognito users, checks checkout and replay, lets the scheduled workers confirm the order, and verifies the DynamoDB timeline, captured SES email, and downloaded S3 invoice. It also checks cross-customer access, oversell protection, and stock restoration after cancellation. It uses temporary loopback ports and removes its own containers, network, volumes, and built API image on exit.

## Tests

Run tests locally with Java 21 and the Maven wrapper:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
```

The test suite includes H2-backed API/error-contract, reservation expiry, and OpenAPI/Postman contract tests; Redis integration tests; MySQL 8.4 Testcontainers concurrency tests for idempotency, oversell prevention, and concurrent cancellation; and Floci Testcontainers tests for Phases 3–6, including RDS migrations, Cognito JWT ownership, EventBridge expiry, and CloudWatch Logs. Container tests require Docker and are skipped automatically when Docker is unavailable.
