# Amazon SNS

**Phase 4 — implemented.** `OutboxPublisher` publishes an `order.status.changed` event to the `order-events` topic once per outbox row. Two SQS queues subscribe with raw message delivery: `timeline-work` for DynamoDB projection and `notification-work` for SES email. Either consumer can retry or dead-letter independently.

## Implemented behavior

- **Topic:** `order-events`, provisioned on startup in the `local` profile by `AwsResourceProvisioner`.
- **Subscriptions:** `timeline-work` and `notification-work` subscribe with protocol `sqs` and `RawMessageDelivery=true`; each queue has its own DLQ and SNS send policy scoped to the topic ARN.
- **Event format:** `StatusEventMessage` contains `eventId`, `eventType` (`order.status.changed`), `orderId`, `status`, and `occurredAtMillis`.
- **Idempotency and ordering:** consumers write receipts keyed by `timeline:<eventId>` and `email:<eventId>`. DynamoDB event keys are `String.format("%013d#%s", occurredAtMillis, eventId)` and queries sort by `eventKey`.
- **DynamoDB timeline:** the timeline consumer stores events keyed by `orderId` and `eventKey`; see [DynamoDB](dynamodb.md).
- **Email:** the notification consumer sends an SES email per unique event; see [SES](ses.md).
- **Resilience:** SDK calls use the Resilience4j `sns` circuit breaker; failures fall back and leave outbox rows pending for retry.

## Configuration

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `ORDER_EVENTS_TOPIC` | `order-events` | SNS topic for order status events |
| `TIMELINE_QUEUE`, `TIMELINE_DLQ` | `timeline-work`, `timeline-work-dlq` | Timeline projection queue |
| `NOTIFICATION_QUEUE`, `NOTIFICATION_DLQ` | `notification-work`, `notification-work-dlq` | Email notification queue |
| `PROJECTION_POLL_INTERVAL_MS` | `1000` | Consumer poll interval |
| `PROJECTION_MAX_MESSAGES` | `5` | Messages per receive |
| `PROJECTION_VISIBILITY_TIMEOUT_MS` | `30000` | Visibility timeout |
| `PROJECTION_RETRY_DELAY_MS` | `5000` | Retry delay after failure |
| `PROJECTION_MAX_RECEIVE_COUNT` | `3` | Receives before DLQ |
| `PROJECTION_WAIT_TIME_MS` | `1000` | Long-poll wait |

## Local checks

```bash
curl -fsS http://localhost:8080/dev/dashboard/sns | jq
curl -fsS -X POST http://localhost:8080/dev/probes/sns \
  -H 'Content-Type: application/json' -d '{"orderId":"sns-probe-order"}' | jq
# Poll workers (the dashboard does this automatically) then check the returned eventId:
curl -fsS -X POST http://localhost:8080/dev/dashboard/workers/timeline | jq
curl -fsS -X POST http://localhost:8080/dev/dashboard/workers/notification | jq
curl -fsS http://localhost:8080/dev/probes/sns/<eventId> | jq
```

The dashboard SNS page lists topic subscriptions and drives a probe through both consumers. `Phase4FlociIntegrationTest` verifies fanout, duplicate suppression, timeline ordering, and SES capture. [Floci SNS](https://github.com/floci-io/floci/blob/main/docs/services/sns.md)
