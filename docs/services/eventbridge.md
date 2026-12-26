# Amazon EventBridge

**Phase 6.** Use rules for inventory reservation expiry and scheduled housekeeping. Core order status still uses SNS. EventBridge targets SQS so processing remains retryable.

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

Provisioning will add the target queue policy. **Planned application check:** an expired reservation produces one compensating stock update. [Floci EventBridge](https://github.com/floci-io/floci/blob/main/docs/services/eventbridge.md)
