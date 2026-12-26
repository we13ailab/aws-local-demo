# Amazon EventBridge

**Phase 6 — reservation expiry implemented.** In the `local` profile, EventBridge provisions a `rate(1 minute)` rule with an SQS target. The API records each reservation deadline in MySQL. The SQS consumer locks due `PLACED` orders, marks them `EXPIRED`, releases stock, and writes an outbox event in one transaction. Repeated ticks are safe because only still-`PLACED` orders can expire. Confirmed orders are not affected. Other profiles can enable expiry and configure the rule and queue names through environment settings.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" sqs create-queue --queue-name expiry-work
aws --endpoint-url "$FLOCI_URL" events put-rule --name expiry-events \
  --event-pattern '{"source":["flashsale.orders"],"detail-type":["reservation.expired"]}'
aws --endpoint-url "$FLOCI_URL" events put-targets --rule expiry-events \
  --targets '[{"Id":"expiry-queue","Arn":"arn:aws:sqs:us-east-1:000000000000:expiry-work"}]'
aws --endpoint-url "$FLOCI_URL" events put-events \
  --entries '[{"Source":"flashsale.orders","DetailType":"reservation.expired","Detail":"{\"orderId\":\"probe\"}"}]'
aws --endpoint-url "$FLOCI_URL" sqs receive-message \
  --queue-url "$FLOCI_URL/000000000000/expiry-work" --wait-time-seconds 2
```

`EventBridgeExpiryProvisioner` creates the scheduled rule, target queue, dead-letter queue, and a queue policy scoped to the rule ARN. `Phase6IntegrationTest` verifies the rule target and sends a tick through SQS to check that stock is restored once. [Floci EventBridge](https://github.com/floci-io/floci/blob/main/docs/services/eventbridge.md)
