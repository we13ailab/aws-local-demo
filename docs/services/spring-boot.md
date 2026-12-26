# Spring Boot 4.x / Java 21

**Phase 0.** The API process, Actuator health endpoint, profile configuration, validation, and Flyway migrations are implemented. Separate order and notification worker processes come in the messaging phase. AWS endpoints remain configurable so local and cloud deployments can use the same code.

**API check:**

```bash
java -version
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn -pl api spring-boot:run
curl -fsS http://localhost:8080/actuator/health
curl -fsS http://localhost:8080/v3/api-docs
```

Start MySQL first, or use `docker compose up --build -d` from the repository root. [Spring Boot 4 reference](https://docs.spring.io/spring-boot/4.0/)
