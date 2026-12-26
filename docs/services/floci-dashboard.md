# Local dashboards

There are two local inspection tools:

1. **Application demo dashboard** at `http://localhost:8080/dashboard` (mapped only in the `local` profile).
2. **Floci console** at `http://localhost:4566/_floci/ui` for raw emulator resources.

## Application demo dashboard

The dashboard is a self-contained static SPA served from `api/src/main/resources/dashboard/` and backed by local-profile-only `/dev/dashboard/**` APIs. It requires no build step or external assets. Features:

- **Overview:** profile-safe summary, MySQL counts (products, orders, pending/published outbox rows, worker receipts, timeline events, invoices), recent orders, and links to Swagger, OpenAPI, health, and Floci.
- **Order Journey:** one click creates a product and stock, places an order, publishes the outbox, polls the order/timeline/notification workers, captures an SES email, stores an S3 invoice, and displays each behind-the-scenes step with timing, payloads, the DynamoDB timeline, and the presigned invoice link.
- **SQS:** live queue depths, visibility timeouts, redrive policies and access policies, normal/failing probes, receipt lookup, DLQ redrive, manual worker polls, and outbox publish.
- **SNS:** topic ARN, subscriptions with raw-delivery status, a live probe that waits for both consumers, and worker triggers.
- **DynamoDB:** table description, recent scanned items, query by order ID, and direct `PutItem` probe.
- **S3:** object listing with presigned download links, probe upload, and order invoice creation.
- **SES:** verified identities, captured inbox from `/_aws/ses`, and test email form.
- **Behind the scenes:** live activity rail showing AWS calls, worker processing, outbox publishes, probe results, and circuit-breaker fallbacks with expandable payload details.

All dashboard APIs are `@Profile("local")` controllers; `prod` does not map the dashboard or `/dev/**`. Local demo credentials live only in the `local` profile and `compose.yaml`.

## Postman

Use the Postman collection and environment in [`postman/`](../../postman/) to run the same API and diagnostic flows without the browser. See [Swagger / OpenAPI](swagger.md).

## Floci console

After `docker compose up --build -d`, open:

```text
http://localhost:4566/_floci/ui
```

Floci starts its console sidecar on demand and redirects to port 4500. The Docker socket mount in `compose.yaml` enables this behavior. The Compose file publishes Floci on loopback, so the local console is not exposed to the wider network. [Floci web console](https://floci.io/floci/ui/)
