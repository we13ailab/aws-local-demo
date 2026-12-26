# AWS Systems Manager Parameter Store

**Phase 5.** Keep non-secret operational settings such as feature switches and notification templates in Parameter Store. Keep database passwords and signing material in Secrets Manager. Load and cache parameters with a clear refresh strategy.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" ssm put-parameter \
  --name /flashsale/local/max-order-quantity --type String --value 5
aws --endpoint-url "$FLOCI_URL" ssm get-parameter \
  --name /flashsale/local/max-order-quantity
```

**Planned application check:** `GET /dev/probes/parameters` returns the parsed non-secret value. [Floci SSM](https://github.com/floci-io/floci/blob/main/docs/services/ssm.md)
