# Amazon CloudWatch

**Phase 6.** Emit structured logs with correlation and order IDs, plus queue lag, failed processing, and order latency metrics. In AWS, use the EKS log collection and metrics integration selected during migration.

**Isolated Floci Logs check:**

```bash
aws --endpoint-url "$FLOCI_URL" logs create-log-group --log-group-name /flashsale/probe
aws --endpoint-url "$FLOCI_URL" logs create-log-stream \
  --log-group-name /flashsale/probe --log-stream-name manual
aws --endpoint-url "$FLOCI_URL" logs put-log-events \
  --log-group-name /flashsale/probe --log-stream-name manual \
  --log-events "timestamp=$(date +%s000),message=probe"
aws --endpoint-url "$FLOCI_URL" logs get-log-events \
  --log-group-name /flashsale/probe --log-stream-name manual
```

**Planned integrated check:** place an order, find its correlation ID in logs, and verify worker success or failure metrics. [Floci CloudWatch](https://github.com/floci-io/floci/blob/main/docs/services/cloudwatch.md)
