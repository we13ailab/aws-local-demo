# MySQL

**Phase 1.** MySQL is the source of truth for products, inventory, orders, and the transactional outbox. The initial schema and APIs are implemented with Spring Data JPA entities/repositories and Flyway migrations. A plain MySQL container supports local development; Phase 5 switches the JDBC URL to Floci RDS MySQL. Never maintain two independent order databases.

**Isolated check:**

```bash
docker compose exec mysql mysql -u app -papp -D flashsale -e 'SELECT 1;'
docker compose exec mysql mysql -u app -papp -D flashsale -e 'SHOW TABLES;'
```

**Local RDS status check:**

```bash
curl -fsS http://localhost:18080/dev/probes/rds | jq
```

The local EKS profile uses Floci RDS MySQL as the application database. For product and order walkthroughs, see [Phase 0–1](../phase-01.md). Compose also provides a standalone MySQL container for API development. Container credentials are local demo values, not production secrets.
