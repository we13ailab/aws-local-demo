# Spring Boot 4.x / Java 21

**Phase 0.** The API process, Actuator health endpoint, profile configuration, validation, and Flyway migrations are implemented. Persistence uses Spring Data JPA with Hibernate and `ddl-auto=validate`; Flyway owns the schema. Write transactions use declarative `@Transactional` on service beans, with idempotency/retry orchestration kept outside the transactional bean. Virtual threads are enabled via `spring.threads.virtual.enabled=true`, and non-critical post-commit audit logging uses `@Async` on the virtual-thread `applicationTaskExecutor`. Separate order and notification worker processes come in the messaging phase. AWS endpoints remain configurable so local and cloud deployments can use the same code.

Follow the mandatory [technical requirements](../tech-requirements.md) for all changes.

**API check:**

```bash
java -version
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am package
SPRING_PROFILES_ACTIVE=local java -jar api/target/api-0.1.0-SNAPSHOT.jar
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8080/v3/api-docs
```

Start MySQL, Redis, and Floci first, or use `docker compose up --build -d` from the repository root. The Docker build includes the `commerce-core` Maven module. [Spring Boot 4 reference](https://docs.spring.io/spring-boot/4.0/)
