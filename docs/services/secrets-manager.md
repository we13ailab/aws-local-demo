# AWS Secrets Manager

**Phase 5.** Store database and signing credentials. The application reads secrets at startup using its AWS identity. Local development uses Floci; real AWS uses role-based access. Do not commit actual values to profile or Helm files.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" secretsmanager create-secret \
  --name flashsale/db --secret-string '{"username":"app","password":"local-only"}'
aws --endpoint-url "$FLOCI_URL" secretsmanager get-secret-value \
  --secret-id flashsale/db --query SecretString --output text
```

**Planned application check:** `GET /dev/probes/secrets` reports only whether the secret was read; it never returns the value. [Floci Secrets Manager](https://github.com/floci-io/floci/blob/main/docs/services/secrets-manager.md)
