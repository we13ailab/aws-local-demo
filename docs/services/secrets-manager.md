# AWS Secrets Manager

**Phase 5 — local integration implemented.** The local profile provisions the configured database and signing secret names when absent, preserves existing values, and checks that both are readable at startup. The RDS datasource reads database credentials from Secrets Manager. Probe and dashboard responses expose only secret IDs and read status; values are never returned. Non-local profiles read the configured secret names through the AWS SDK credential chain and do not provision secrets. Do not commit actual values to profile or Helm files.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" secretsmanager create-secret \
  --name flashsale/db --secret-string '{"username":"app","password":"local-only"}'
aws --endpoint-url "$FLOCI_URL" secretsmanager get-secret-value \
  --secret-id flashsale/db --query SecretString --output text
```

`GET /dev/probes/secrets` reports whether each configured secret can be read; it never returns the value. [Floci Secrets Manager](https://github.com/floci-io/floci/blob/main/docs/services/secrets-manager.md)
