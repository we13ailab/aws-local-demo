# AWS local demo

Java 21 and Spring Boot 4.1.1 flash-sale platform using Spring Data JPA, MySQL, Redis, and AWS services emulated with Floci.

Start with the [phase plan](docs/README.md) and the mandatory [technical requirements](docs/tech-requirements.md). They link individual service guides, isolated check commands, the `dev`/`qa`/`prod` environment plan, and the [migration to AWS](docs/migration-to-aws.md) runbook.

## Current implementation

Phases 0–2 provide a Spring Boot API, Spring Data JPA entities and repositories, Flyway schema, MySQL and Redis containers, Floci, Swagger UI, and product, inventory, and order endpoints. Order creation reserves stock in a declarative `@Transactional` service and uses an idempotency key. Order events are written to an outbox table for the messaging phase. The application enables virtual threads and uses `@Async` for non-critical post-commit audit logging. Redis provides product caching, reservation leases, and order rate limiting behind Resilience4j circuit breakers; MySQL remains authoritative. AWS integrations are not wired to the application yet.

Run with Docker Compose:

```bash
docker compose up --build -d
curl http://localhost:8080/actuator/health
curl http://localhost:8080/v3/api-docs
bash scripts/smoke-api.sh
```

Swagger UI: `http://localhost:8080/swagger-ui.html`. Floci dashboard: `http://localhost:4566/_floci/ui` (starts on demand and needs Docker socket access). The dashboard is intended for local inspection; CLI and HTTP checks remain reproducible.

## Profiles and safety defaults

- `local` supplies demo database defaults, enables Swagger/OpenAPI, and exposes `health,info,metrics,prometheus`.
- `dev` and `qa` inherit required `JDBC_URL`, `DB_USER`, and `DB_PASSWORD` environment variables, enable Swagger/OpenAPI, and expose only `health,info`.
- `prod` also requires explicit database credentials, disables Swagger/OpenAPI and Prometheus metrics, and exposes only the health endpoint.

No database credentials are baked into the shared configuration outside the `local` profile. Local demo credentials in `compose.yaml` are for development only.

## Tests

Run tests locally with Java 21 and the Maven wrapper:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
```

The test suite includes H2-backed API/error-contract tests, Redis integration tests, and MySQL 8.4 Testcontainers concurrency tests for idempotency, oversell prevention, concurrent cancellation, and Redis resilience. Container tests require a running Docker daemon and are skipped automatically when Docker is unavailable.