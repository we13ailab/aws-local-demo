# Amazon DynamoDB

**Phase 4 — implemented.** The application stores a derived order timeline in the `order-timeline` table, keyed by `orderId` and sorted by `eventKey` (`%013d#%s` of `occurredAtMillis` and `eventId`). MySQL remains the source of truth; the table is provisioned with `PAY_PER_REQUEST` billing and `orderId` (HASH) / `eventKey` (RANGE) keys.

## Implemented behavior

- **Writes:** `TimelineProjectionService` writes each unique SNS status event through `DynamoDbTimelineStore.put`; duplicate events are ignored using worker receipts.
- **Reads:** `GET /api/orders/{id}/timeline` returns entries ordered by `eventKey` (oldest first). `GET /dev/dashboard/dynamodb` describes the table and returns recent scanned items; `GET /dev/dashboard/dynamodb/timeline?orderId=...` queries one order.
- **Probe:** `POST /dev/dashboard/dynamodb/probe` writes a demo event directly with `PutItem`.
- **Resilience:** DynamoDB SDK calls use the Resilience4j `dynamodb` circuit breaker and raise a 503 `ProblemDetail` when unavailable.

## Configuration

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `ORDER_TIMELINE_TABLE` | `order-timeline` | DynamoDB table name |
| `MESSAGING_PROVISION_RESOURCES` | `false` globally, `true` in `local` | Create table/resources at startup |

## Local checks

```bash
curl -fsS http://localhost:8080/dev/dashboard/dynamodb | jq
curl -fsS "http://localhost:8080/dev/dashboard/dynamodb/timeline?orderId=<orderId>" | jq
curl -fsS -X POST http://localhost:8080/dev/dashboard/dynamodb/probe \
  -H 'Content-Type: application/json' -d '{"orderId":"dynamo-probe-order"}' | jq
```

Run the dashboard order journey or `POST /dev/dashboard/journey` to see `PLACED` and `CONFIRMED` timeline entries. Batch-write support can be added when importing historical orders. [Floci DynamoDB](https://github.com/floci-io/floci/blob/main/docs/services/dynamodb.md)
