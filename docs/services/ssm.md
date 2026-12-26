# AWS Systems Manager Parameter Store

**Phase 5 — local integration implemented.** The local profile provisions non-secret settings for maximum order quantity and notification subject format. `PlatformSettingsService` reads them from Parameter Store and caches values for `SSM_CACHE_TTL`; on an AWS failure it uses the last cached value when available, and notification formatting has a safe default. Database passwords and signing material belong in Secrets Manager.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" ssm put-parameter \
  --name /flashsale/local/max-order-quantity --type String --value 5
aws --endpoint-url "$FLOCI_URL" ssm get-parameter \
  --name /flashsale/local/max-order-quantity
```

`GET /dev/probes/parameters` returns the parsed non-secret values and cache TTL. [Floci SSM](https://github.com/floci-io/floci/blob/main/docs/services/ssm.md)
