# MySQL

**Phase 1.** MySQL is the source of truth for products, inventory, orders, and the transactional outbox. Start with a plain MySQL container for fast development; Phase 5 switches the JDBC URL to Floci RDS MySQL. Never maintain two independent order databases.

**Isolated check after the Compose stack exists:**

```bash
docker compose exec mysql mysql -u app -papp -D flashsale -e 'SELECT 1;'
docker compose exec mysql mysql -u app -papp -D flashsale -e 'SHOW TABLES;'
```

**Planned API check:**

```bash
curl -fsS -X POST http://localhost:8080/dev/probes/mysql
```

The probe will write and read a disposable row. The actual container credentials will be supplied through local configuration, not committed as production secrets.
