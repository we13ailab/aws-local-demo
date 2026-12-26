# Agent instructions

Before making any change in this repository, read [docs/tech-requirements.md](docs/tech-requirements.md). It is the mandatory engineering contract for all contributors and agents.

Key requirements in brief:

- Java 21, Spring Boot 4.1.1, Maven wrapper (`./mvnw`).
- Use Spring Data JPA repositories and entities; do not introduce `JdbcTemplate` or raw JDBC.
- Use declarative `@Transactional` at service boundaries and separate transactional beans from idempotency/retry orchestration.
- Enable and use virtual threads (`spring.threads.virtual.enabled=true`) and `@Async` only for non-critical post-commit side effects.
- Prefer records for immutable models/DTOs, enums for states, constructor injection, and OOP/SOLID package responsibilities.
- Keep Flyway as the schema owner, use `ProblemDetail` API errors, profile-safe configuration, structured logging, and no secrets in the repo.
- Use Resilience4j for required external-call resilience (for example Redis circuit breakers) with safe fallbacks; keep Redis/async off the order and stock correctness path.
- Add/maintain H2 HTTP/error tests and Testcontainers MySQL concurrency tests. Run `./mvnw -pl api -am verify` and `docker compose config -q` before finishing.
- Update docs when behavior, configuration, or requirements change.
