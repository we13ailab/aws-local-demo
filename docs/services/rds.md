# Amazon RDS for MySQL

**Phase 5.** Provision Floci RDS MySQL and switch the same Spring Data JPA datasource configuration used by Phase 1. MySQL stays the only order database. Run Flyway against RDS and rerun catalog, order, and stock tests.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" rds create-db-instance \
  --db-instance-identifier flashsale-db --db-instance-class db.t3.micro \
  --engine mysql --master-username root --master-user-password local-only-password \
  --allocated-storage 20
aws --endpoint-url "$FLOCI_URL" rds wait db-instance-available --db-instance-identifier flashsale-db
aws --endpoint-url "$FLOCI_URL" rds describe-db-instances \
  --db-instance-identifier flashsale-db --query 'DBInstances[0].Endpoint'
```

Use the **returned** host and port for JDBC; do not assume port 7001. Floci starts a real MySQL container and exposes a TCP proxy through its configured port range. The password above is local demo data only. [Floci RDS](https://github.com/floci-io/floci/blob/main/docs/services/rds.md)
