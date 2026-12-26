# Amazon CloudWatch

**Phase 6 — probe and local telemetry implemented.** The app emits ECS structured logs and Micrometer order, cache, outbox, and worker metrics. The local-only CloudWatch Logs probe writes a structured event with a generated event ID into Floci. In local Floci EKS, Prometheus scrapes app metrics, Alloy sends namespace-scoped pod logs to Loki, and OpenTelemetry exports traces to Tempo. AWS log shipping and metric export still need a production EKS observability integration; the application does not synchronously ship each request log. See [local observability](observability.md).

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
