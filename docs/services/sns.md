# Amazon SNS

**Phase 4.** Publish `order.status.changed` once from the outbox. Subscribe separate SQS queues for timeline projection and email notification so either consumer can retry independently.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" sns create-topic --name order-events
aws --endpoint-url "$FLOCI_URL" sns publish \
  --topic-arn arn:aws:sns:us-east-1:000000000000:order-events \
  --message '{"orderId":"probe","status":"PLACED"}'
```

**Fanout check after queue subscription and policy are provisioned:**

```bash
aws --endpoint-url "$FLOCI_URL" sqs receive-message \
  --queue-url "$FLOCI_URL/000000000000/timeline-work" --wait-time-seconds 2
```

The provisioning script will create the SNS subscription and SQS resource policy. **Planned application check:** `POST /dev/probes/sns` publishes a tagged probe and confirms its queue delivery. [Floci SNS](https://github.com/floci-io/floci/blob/main/docs/services/sns.md)
