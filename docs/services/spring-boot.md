# Spring Boot 4.x / Java 21

**Phase 0.** Build an API process and separate order and notification worker processes from one Maven repository. Use Actuator health endpoints, environment-based configuration, validation, and Flyway migrations. Keep AWS endpoints configurable so local and cloud deployments use the same code.

**Planned API check:**

```bash
java -version
./mvnw -pl api spring-boot:run
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8080/v3/api-docs
```

`api` and `./mvnw` will be created in Phase 0. [Spring Boot 4 reference](https://docs.spring.io/spring-boot/4.0/)
