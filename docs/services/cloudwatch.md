# Amazon CloudWatch

**Phase 6 — observability probe implemented.** The app emits ECS structured logs and Micrometer order, cache, outbox, and worker metrics. The local-only CloudWatch Logs probe writes a structured event with a generated event ID into Floci. AWS log shipping and metric export use the EKS observability integration selected during migration; the application does not synchronously ship each request log.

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

Run `POST /dev/probes/cloudwatch`, then inspect the returned log group and stream with `aws logs get-log-events`. `Phase6IntegrationTest` verifies the probe is written. [Floci CloudWatch](https://github.com/floci-io/floci/blob/main/docs/services/cloudwatch.md)
