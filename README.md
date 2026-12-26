# AWS local demo

Java 21 and Spring Boot 4.x flash-sale platform using MySQL, Redis, and AWS services emulated with Floci.

Start with the [phase plan](docs/README.md). It links individual service guides, isolated check commands, the `dev`/`qa`/`prod` environment plan, and the [migration to AWS](docs/migration-to-aws.md) runbook.

## Current implementation

Phases 0 and 1 provide a Spring Boot API, Flyway schema, MySQL and Redis containers, Floci, Swagger UI, and product, inventory, and order endpoints. Order creation reserves stock in a database transaction and uses an idempotency key. Order events are written to an outbox table for the messaging phase. Redis and AWS integrations are not wired to the application yet.

Run with Docker Compose:

```bash
docker compose up --build -d
curl http://localhost:8080/actuator/health
curl http://localhost:8080/v3/api-docs
bash scripts/smoke-api.sh
```

Swagger UI: `http://localhost:8080/swagger-ui.html`. Floci dashboard: `http://localhost:4566/_floci/ui` (starts on demand and needs Docker socket access). The dashboard is intended for local inspection; CLI and HTTP checks remain reproducible.

Build and run tests locally with Java 21:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn -pl api -am test
```

Commands marked *planned* in the service guides become runnable as their phases are completed.
