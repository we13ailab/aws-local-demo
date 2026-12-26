# Amazon RDS for MySQL

**Phase 5 — local integration implemented.** With `RDS_MANAGED=true` in the `local` profile, startup provisions or discovers the Floci RDS MySQL instance, reads its endpoint and port, and configures the Spring Data JPA datasource before Flyway runs. MySQL remains the only order database. The default local profile enables this path; set `RDS_MANAGED=false` to use the normal configured datasource during tests or local debugging.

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

`GET /dev/probes/rds` reports the instance metadata. `Phase5PlatformIntegrationTest` exercises instance provisioning and migrations against the returned endpoint when Docker is available. Non-local profiles do not provision RDS; configure their datasource and infrastructure through deployment settings.
