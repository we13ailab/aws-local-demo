# Amazon SES

**Phase 4.** Send order confirmation and shipment email from an SQS notification worker. Email send is idempotent by order event ID. In local runs, inspect captured messages in Floci.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" ses verify-email-identity --email-address sender@example.com
aws --endpoint-url "$FLOCI_URL" ses verify-email-identity --email-address buyer@example.com
aws --endpoint-url "$FLOCI_URL" ses send-email --from sender@example.com \
  --destination ToAddresses=buyer@example.com \
  --message 'Subject={Data=Order test},Body={Text={Data=Your order was accepted}}'
curl -fsS "$FLOCI_URL/_aws/ses"
```

**Planned application check:** place an order, then inspect the SES capture for its order ID. [Floci SES](https://github.com/floci-io/floci/blob/main/docs/services/ses.md)
