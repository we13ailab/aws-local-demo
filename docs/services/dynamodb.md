# Amazon DynamoDB

**Phase 4.** Store an order timeline projection keyed by `orderId` and sorted by event time plus event ID. It is a derived read model; MySQL remains the source of truth. Consumers must tolerate duplicate and out-of-order events.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" dynamodb create-table --table-name order-timeline \
  --attribute-definitions AttributeName=orderId,AttributeType=S AttributeName=eventKey,AttributeType=S \
  --key-schema AttributeName=orderId,KeyType=HASH AttributeName=eventKey,KeyType=RANGE \
  --billing-mode PAY_PER_REQUEST
aws --endpoint-url "$FLOCI_URL" dynamodb put-item --table-name order-timeline \
  --item '{"orderId":{"S":"probe"},"eventKey":{"S":"001#probe"},"status":{"S":"PLACED"}}'
aws --endpoint-url "$FLOCI_URL" dynamodb query --table-name order-timeline \
  --key-condition-expression 'orderId = :id' --expression-attribute-values '{":id":{"S":"probe"}}'
```

**Planned API check:** `GET /api/orders/{id}/timeline`. [Floci DynamoDB](https://github.com/floci-io/floci/blob/main/docs/services/dynamodb.md)
