# Amazon SQS

**Phase 3.** `order-work` decouples order placement from fulfillment. Add a dead letter queue, visibility timeout, retry handling, and consumer idempotency. The MySQL outbox prevents a committed order from losing its publish step.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" sqs create-queue --queue-name order-work
aws --endpoint-url "$FLOCI_URL" sqs send-message \
  --queue-url "$FLOCI_URL/000000000000/order-work" --message-body '{"probe":true}'
aws --endpoint-url "$FLOCI_URL" sqs receive-message \
  --queue-url "$FLOCI_URL/000000000000/order-work" --wait-time-seconds 2
```

**Planned application check:** `POST /dev/probes/sqs` returns a correlation ID; the worker records receipt, and `GET /dev/probes/sqs/{id}` reports it. The final test also redrives a failed message from the DLQ. [Floci SQS](https://github.com/floci-io/floci/blob/main/docs/services/sqs.md)
