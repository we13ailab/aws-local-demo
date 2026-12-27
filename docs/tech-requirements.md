# Technical requirements and engineering standards

This document is mandatory for everyone—including coding agents—making changes to this repository. It records the required technology choices, architecture rules, and quality bar for the flash-sale platform. Update it when requirements change rather than silently diverging from it.

## 1. Required technology stack

- **Java 21** with modern language features: records for immutable data, enums for state, sealed types/pattern matching where they improve clarity, `Instant`/`java.time`, and text blocks only when helpful.
- **Spring Boot 4.1.1 / Spring Framework 7** with constructor injection and Spring configuration properties.
- **Spring Data JPA + Hibernate** for all relational persistence.
  - Use `JpaRepository` interfaces with derived query methods or JPQL `@Query` methods.
  - Do **not** add `JdbcTemplate`, `NamedParameterJdbcTemplate`, raw JDBC rows, or manual `RowMapper` code. Existing tests should use repositories instead of direct SQL where practical.
  - Flyway owns the schema; Hibernate runs with `spring.jpa.hibernate.ddl-auto=validate` and `spring.jpa.open-in-view=false`.
  - Database migrations are append-only once shared; add a new `V*__*.sql` migration for schema changes.
- **MySQL 8.4** as the source of truth, with **H2** only for fast unit/HTTP tests and **Testcontainers MySQL 8.4** for real database and concurrency tests.
- **Redis, AWS services, and Floci** are implemented through Phase 4 and documented in their service guides. Keep business logic portable so `local`, `dev`, `qa`, and `prod` differ only by configuration and infrastructure. MySQL remains authoritative; Redis cache/lease expiry must never silently cancel committed orders or bypass database stock protection. Use **Resilience4j** (circuit breakers/retries/time limiters as appropriate) for Redis and other external calls, with safe fallbacks and structured logging. Do not put Redis or async side effects on the correctness path for stock, idempotency, or outbox durability.
- **AWS SDK v2** clients are configured from `app.aws.*` environment variables. `local` uses Floci endpoint overrides and demo credentials; `dev`, `qa`, and `prod` use the SDK default credential and endpoint chain with environment-scoped resource names. Local diagnostic endpoints (`/dev/probes/**`, `/dev/dashboard/**`) and the `/dashboard` UI are mapped only in the `local` profile.
- **Maven wrapper** (`./mvnw`) for reproducible builds. Use Java 21 when running Maven.
- **Micrometer/OpenTelemetry**, structured ECS logging, and Spring Boot Actuator for observability.

## 2. Persistence and transaction rules

- JPA entities are **classes**, not records: they need a protected no-argument constructor, mutable managed state, and field access. Keep fields private, expose meaningful getters and domain methods, and avoid public setters.
- Use **records** for API/domain read models, request DTOs, event payloads, query results, and service outcomes. Use **enums** instead of magic strings for states such as `OrderStatus`.
- Repositories are interfaces extending `JpaRepository`; put persistence queries in repositories, not services or controllers.
- Use declarative **`@Transactional`** on service methods:
  - Class-level `@Transactional(readOnly = true)` for read-heavy services; override with `@Transactional` on write methods.
  - Keep transaction boundaries at the service/use-case layer, never in controllers.
  - Avoid self-invocation of transactional methods; Spring proxies only intercept external calls.
  - Do not catch database/constraint exceptions inside the same transaction expecting recovery. Put the transactional unit in a separate bean (for example `OrderTransactionService`) and handle duplicate-key/idempotency recovery in the outer orchestration service (`OrderService`).
- Use atomic conditional JPQL `@Modifying` updates for stock operations (`reserve`, `release`, `adjustStock`) and pessimistic locking (`@Lock(PESSIMISTIC_WRITE)`) for order state transitions. Add `@Version` optimistic locking when an entity gains concurrent mutable updates that are not already serialized.
- Explicitly manage persistent context side effects with `flushAutomatically`/`clearAutomatically` on bulk updates, and re-read entities when fresh state is required.
- Idempotency and stock correctness must be enforced in the database, not only in application memory. Concurrency-sensitive changes require real MySQL tests.

## 3. Concurrency, async, and virtual threads

- Enable Java 21 virtual threads through `spring.threads.virtual.enabled=true` so request handling and blocking I/O can scale cheaply.
- Configure `@Async` through the Spring-managed `applicationTaskExecutor` backed by virtual threads (`SimpleAsyncTaskExecutor#setVirtualThreads(true)`). Do not create ad-hoc unbounded `new Thread(...)` or unmanaged pools.
- Use `@Async` only for non-critical, post-commit side effects such as audit logging, metrics, notifications, or projections. Never rely on `@Async` for order correctness, stock updates, or outbox durability.
- Keep transactional work synchronous. Trigger async work after the transactional method returns so a rollback cannot leak a side effect.
- Prefer cooperative/lock-free database queries and short transactions. Avoid blocking or `synchronized` code on virtual threads where possible; keep tests deterministic with latches/executors rather than sleeps.
- Async tests must verify the configured executor uses virtual threads where practical.

## 4. OOP, SOLID, and architecture

- Package responsibilities are explicit:
  - `commerce-core` — framework-free, use-case-neutral commerce contracts and domain policies; it must not depend on Spring, AWS SDKs, persistence, or the flash-sale example.
  - `controller` — HTTP boundary and request validation only.
  - `service` — use cases, orchestration, idempotency, metrics, and transaction boundaries.
  - `transaction`/transactional service beans — a single atomic unit of work.
  - `repository` — Spring Data JPA interfaces.
  - `entity` — persistence mappings and invariants.
  - `model` — immutable API/domain records and enums.
  - `dto` — validated request records.
  - `exception` — domain exceptions and `ProblemDetail` mapping.
  - `config` and `util` — framework configuration and small stateless helpers.
- Follow **SOLID**:
  - Single responsibility: controllers do not persist, repositories do not contain business rules, entities enforce their own state transitions.
  - Open/closed and dependency inversion: depend on interfaces/abstractions where appropriate; inject collaborators through constructors, never field injection.
  - Interface segregation: keep repository interfaces focused on the operations the application needs.
  - Liskov substitution: subtypes/implementations must honor contracts and invariants.
- Prefer composition over inheritance. Keep classes small, cohesive, and stateless unless state is intentional.
- Use `final` fields for dependencies, constructor injection, meaningful names, and early returns/guard clauses.
- Avoid duplicate logic (DRY), speculative abstractions (YAGNI), and static mutable state. Keep methods short enough to test and read.

## 5. Coding standards and API quality

- Format with 4-space indentation, consistent bracing, and the existing package naming style. No Lombok; prefer records and explicit, readable code.
- Use Jakarta Bean Validation on request records and return consistent `application/problem+json` `ProblemDetail` responses for validation, missing headers, malformed JSON, wrong methods/media types, not-found, and conflict errors.
- Do not leak stack traces, SQL, secrets, or internal exception messages to API clients. Domain errors use `ApiException` with an appropriate `HttpStatus`.
- Log with SLF4J structured key-value logging (`log.atInfo().addKeyValue(...)`); never log passwords, tokens, raw credentials, or unnecessary customer PII. Do not use `System.out`.
- Configuration:
  - No secrets or production credentials in shared config or docs.
  - Only the `local` profile may supply demo fallback credentials.
  - `prod` disables Swagger/OpenAPI and Prometheus/Actuator metrics exposure; keep diagnostic endpoints profile-restricted.
  - Provide database and endpoint settings through environment variables with fail-fast behavior outside `local`.
- Containers run as non-root users; keep local ports bound to loopback; add `.dockerignore` entries for build artifacts and IDE files.
- Keep changes backwards compatible for the public HTTP contract unless a deliberate migration is documented.

## 6. Testing requirements

- Every behavior change needs automated tests. Use JUnit 6, MockMvc for HTTP contract/error-shape tests, and `@SpringBootTest` with the `test` profile for fast H2 tests.
- Use endpoint tests for success paths, validation failures, and `ProblemDetail` error shapes.
- Use `@Testcontainers` with MySQL 8.4 for transaction, locking, and concurrency tests, including same-key idempotency, oversell prevention, and concurrent cancellation. Gracefully skip container tests only when Docker is unavailable via `@Testcontainers(disabledWithoutDocker = true)`.
- Tests must be deterministic: randomized unique SKUs/keys, latches/executors for coordination, bounded timeouts, no sleeps, and no shared mutable fixtures between tests.
- Keep tests aligned with repositories/JPA where possible instead of introducing raw SQL test helpers.
- Required verification before finishing:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
docker compose config -q
```

## 7. Definition of done for agents and contributors

Before completing a change, confirm:

- [ ] Spring Data JPA is used; no new `JdbcTemplate` or raw JDBC code.
- [ ] External calls such as Redis, SQS, SNS, DynamoDB, S3, and SES use Resilience4j where failure handling is required, with safe fallbacks and no impact on order/stock correctness.
- [ ] OpenAPI annotations, Postman collection/environment, and docs cover new endpoints; new behavior is documented before finishing.
- [ ] `@Transactional` is applied at service/use-case boundaries with `readOnly` for reads; rollback/retry orchestration is outside the transactional bean.
- [ ] Blocking request work and `@Async` tasks use virtual threads via the configured executor; async is not on the correctness path.
- [ ] Records, enums, validation, and `ProblemDetail` are used consistently.
- [ ] OOP/SOLID responsibilities and constructor injection are respected.
- [ ] Schema changes are in a new Flyway migration and validate cleanly.
- [ ] Tests cover behavior, errors, and concurrency where relevant; `./mvnw -pl api -am verify` passes.
- [ ] Docs, profile/security defaults, and `compose.yaml` remain accurate; no secrets are committed.
