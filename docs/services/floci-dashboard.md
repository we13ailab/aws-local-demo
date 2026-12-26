# Local dashboards

There are three local inspection tools:

1. **Application demo dashboard** at `http://localhost:8080/dashboard` when running the Compose API, or `http://localhost:18080/dashboard` after the local EKS deployment script starts its port-forward (mapped only in the `local` profile).
2. **Floci console** at `http://localhost:4566/_floci/ui` for raw emulator resources.
3. **Grafana** at `http://localhost:3000` after the Floci EKS deployment script starts its port-forward.

## Application demo dashboard

The dashboard is a self-contained static SPA served from `api/src/main/resources/dashboard/` and backed by local-profile-only `/dev/dashboard/**` APIs. It requires no build step or external assets. Features:

- **Overview:** profile-safe summary, MySQL counts (products, orders, pending/published outbox rows, worker receipts, timeline events, invoices), recent orders, and links to Swagger, OpenAPI, health, and Floci.
- **Order Journey:** one click creates a product and stock, places an order, publishes the outbox, polls the order/timeline/notification workers, captures an SES email, stores an S3 invoice, and displays each behind-the-scenes step with timing, payloads, the DynamoDB timeline, and the presigned invoice link.
- **SQS:** live queue depths, visibility timeouts, redrive policies and access policies, normal/failing probes, receipt lookup, DLQ redrive, manual worker polls, and outbox publish.
- **SNS:** topic ARN, subscriptions with raw-delivery status, a live probe that waits for both consumers, and worker triggers.
- **DynamoDB:** table description, recent scanned items, query by order ID, and direct `PutItem` probe.
- **S3:** object listing with presigned download links, probe upload, and order invoice creation.
- **SES:** verified identities, captured inbox from `/_aws/ses`, and test email form.
- **Security & Platform:** MySQL/Flyway and Redis summaries, Floci RDS state, Secrets Manager, SSM, KMS, IAM/STS, and probes.
- **Events & Identity:** EventBridge expiry rule and queue, manual expiry tick, local Cognito user signup/confirmation/token issuance, and CloudWatch Logs probe.
- **ECR · EKS · Helm:** current image tag and digest, cluster state, API and worker replica readiness, and a derived step-by-step deployment status.
- **Behind the scenes:** live activity rail showing AWS calls, worker processing, outbox publishes, probe results, and circuit-breaker fallbacks with expandable payload details.
- **Grafana observability:** the sidebar link opens the locally provisioned Grafana dashboards for business metrics, API/worker service metrics, logs, and traces.

Use the top-bar theme button to switch between light and dark themes. The dashboard follows the system theme until a choice is made, then saves that choice in browser storage. The footer shows the current year and credits @we13ailab.

All dashboard APIs are `@Profile("local")` controllers; `prod` does not map the dashboard or `/dev/**`. Local demo credentials live only in the `local` profile and `compose.yaml`.

The Phase 7 deployment page reads ECR/EKS metadata through the local AWS endpoint and reads Kubernetes deployments with a namespaced read-only service account. Run `scripts/deploy-floci-eks.sh` from the host to build and push the image, create or reuse the cluster, install the Helm API, worker, and observability workloads, and check rollout health. Grafana links from the sidebar when deployed by this script. See the [observability guide](observability.md) for data sources, dashboards, and retention limits. The Overview includes 19 cards covering services implemented through Phase 7.

## Postman

Use the Postman collection and environment in [`postman/`](../../postman/) to run the same API and diagnostic flows without the browser. See [Swagger / OpenAPI](swagger.md).

## Floci console

After `docker compose up --build -d`, open:

```text
http://localhost:4566/_floci/ui
```

Floci starts its console sidecar on demand and redirects to port 4500. The Docker socket mount in `compose.yaml` enables this behavior. The Compose file publishes Floci on loopback, so the local console is not exposed to the wider network. [Floci web console](https://floci.io/floci/ui/)
