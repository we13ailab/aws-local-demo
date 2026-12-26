# Amazon SQS

**Phase 3 — implemented.** `order-work` decouples order placement from fulfillment. Each order placement writes an `order.placed` row to the MySQL outbox in the same transaction as the order. `OutboxPublisher` polls pending rows and sends work to `order-work`; failures leave the row unpublished for retry. `OrderWorkConsumer` processes messages and confirms the order inside a pessimistic-locked MySQL transaction. Worker receipts make duplicate and redelivered messages harmless.

## Implemented behavior

- **Queues:** `order-work` with dead-letter queue `order-work-dlq` (`maxReceiveCount`), `timeline-work` + `timeline-work-dlq`, and `notification-work` + `notification-work-dlq`.
- **Outbox publishing:** payloads keep `{orderId,status}`; transport messages use `QueueEventMessage` / `StatusEventMessage` envelopes. A status event is published to SNS once per outbox row; non-status events are also sent to `order-work`.
- **Order worker:** `PLACED -> CONFIRMED` happens once via `WorkerTransactionService`; a receipt row and the `order.status.changed` outbox row are written in the same transaction.
- **Retries and DLQ:** failed polls set the message visibility timeout (`retry-delay-ms`) so it becomes visible again; after `maxReceiveCount` receives SQS moves it to the DLQ. `POST /dev/probes/sqs/redrive` starts an SQS `StartMessageMoveTask` from `order-work-dlq` back to `order-work`.
- **Resilience:** AWS SDK calls go through the Resilience4j `sqs` circuit breaker in `AwsResilience`; failures log and fall back safely.

## Configuration

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `ORDER_WORK_QUEUE`, `ORDER_WORK_DLQ` | `order-work`, `order-work-dlq` | Order work queue and DLQ |
| `ORDER_WORK_MAX_MESSAGES` | `5` | Messages per receive |
| `ORDER_WORK_VISIBILITY_TIMEOUT_MS` | `30000` | Visibility timeout |
| `ORDER_WORK_RETRY_DELAY_MS` | `5000` | Delay before retrying a failed message |
| `ORDER_WORK_MAX_RECEIVE_COUNT` | `3` | Receives before DLQ |
| `ORDER_WORK_POLL_INTERVAL_MS` | `1000` | Scheduled poll interval |
| `SQS_WAIT_TIME_MS` | `1000` | Long-poll wait |
| `OUTBOX_POLL_INTERVAL_MS`, `OUTBOX_BATCH_SIZE` | `1000`, `20` | Outbox publisher cadence and batch size |

Local endpoint URL is derived from `AWS_ENDPOINT_URL` + `AWS_ACCOUNT_ID` when an endpoint override is configured; real AWS uses SDK queue lookup. `compose.yaml` sets `AWS_PUBLIC_ENDPOINT_URL=http://localhost:4566` and local demo credentials.

## Local checks

```bash
docker compose up --build -d
curl -fsS -X POST http://localhost:8080/dev/probes/sqs \
  -H 'Content-Type: application/json' -d '{"fail":false}' | jq
# Use the returned correlationId:
curl -fsS http://localhost:8080/dev/probes/sqs/<correlationId> | jq
# Simulate retries toward the DLQ and start redrive:
curl -fsS -X POST http://localhost:8080/dev/probes/sqs \
  -H 'Content-Type: application/json' -d '{"fail":true}' | jq
curl -fsS -X POST http://localhost:8080/dev/probes/sqs/redrive | jq
```

The local dashboard SQS page shows live queue depths, redrive policies, and action traces. `SqsFlociIntegrationTest` verifies outbox publishing, worker idempotency, probe receipts, DLQ delivery, and redrive against Floci. [Floci SQS](https://github.com/floci-io/floci/blob/main/docs/services/sqs.md)
