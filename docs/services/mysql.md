# MySQL

**Phase 1.** MySQL is the source of truth for products, inventory, orders, and the transactional outbox. The initial schema and APIs are implemented with Spring Data JPA entities/repositories and Flyway migrations. A plain MySQL container supports local development; Phase 5 switches the JDBC URL to Floci RDS MySQL. Never maintain two independent order databases.

**Isolated check:**

```bash
docker compose exec mysql mysql -u app -papp -D flashsale -e 'SELECT 1;'
docker compose exec mysql mysql -u app -papp -D flashsale -e 'SHOW TABLES;'
```

**Planned API check:**

```bash
curl -fsS -X POST http://localhost:8080/dev/probes/mysql
```

The probe is for a later phase. For the implemented MySQL-backed product and order APIs, follow the [Phase 0–1 walkthrough](../phase-01.md). The actual container credentials are local demo values, not production secrets.
