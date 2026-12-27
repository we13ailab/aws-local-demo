# Low-Level Design

The [High-Level Design](hld.md) describes the deployment and services. This document follows the implemented checkout and fulfillment paths from the HTTP request to the resulting database changes and downstream artifacts.

## Request and response components

![C4 component diagram showing inbound checkout, transactional persistence, and HTTP responses](diagrams/checkout-components.svg)

[PlantUML source](diagrams/checkout-components.puml)

| Component | Responsibilities and boundaries |
| --- | --- |
| `SecurityConfiguration` | When Cognito is enabled, requires a valid access token for `/api/orders/**`. The JWT provides the customer subject used by create, get, and cancel. |
| `CatalogController` and `CatalogService` | Create and read products and adjust stock. Catalog reads can use the Redis product cache. Stock updates use MySQL, and cache invalidation runs after commit. |
| `OrderController` | Validates the JSON body and `Idempotency-Key` header. When authenticated, it requires `customerId` to match the JWT subject. It converts the service result into `201 Created` or `200 OK`. |
| `OrderService` | Checks the order rate limit, looks up prior requests, and delegates new writes to the transactional service. After a conflict, it can look up and return a matching concurrent winner. After a successful commit it updates counters, opens the optional Redis lease, and invokes asynchronous audit logging. |
| `OrderTransactionService` | Commits the stock reservation, `PLACED` order, and `order.placed` outbox event together. It also handles cancellation and expiry under database locks. |
| Spring Data repositories and Flyway | Repositories execute conditional stock updates, locked order queries, and entity persistence. The database enforces uniqueness for customer/key pairs and worker receipts. Flyway owns schema changes. |
| `ApiExceptionHandler` | Converts request and domain errors into ProblemDetail responses. The security filter handles authentication failures before the controller. |
| `OutboxPublisher` | Polls committed pending rows. It sends status updates to SNS and sends work events to SQS for event types other than `order.status.changed`. It marks a row published after the required sends succeed. |
| `OrderWorkConsumer` and `WorkerTransactionService` | Poll SQS, deduplicate by event ID, and lock the order before confirming it. Confirmation, the follow-up status outbox row, and the receipt commit together. The consumer acknowledges successful processing or duplicates. |
| `TimelineWorkConsumer` and `TimelineProjectionService` | Consume status messages from the timeline queue and write a DynamoDB item using the order ID and a stable event key. The client can read the projection before all events have arrived. |
| `NotificationWorkConsumer` and `NotificationService` | Consume status messages from the notification queue, check an email receipt, send via SES, and record the receipt. SES delivery and the database receipt are separate effects, so a failure between them can produce a duplicate email. |
| `OrderFulfillmentController`, `OrderTimelineService`, and `InvoiceService` | Expose timeline lookup, invoice creation, and URL generation after checking ownership when authenticated. Invoice create writes the private S3 object and records its reference in MySQL. The URL endpoint signs a direct S3 GET against that reference. |
| `EventBridgeExpiryProvisioner` and `ReservationExpiryConsumer` | Configure the local EventBridge schedule and handle expiry ticks. MySQL determines which reservations are due. Expiry releases stock and writes an outbox status event within the transaction. |
| `DemoJourneyService` | Drives the local demo through product setup, placement, worker processing, and artifact checks. Its diagnostic UI exposes timings and results for each step. |

## Checkout contract

`POST /api/orders` takes `Content-Type: application/json`, an `Idempotency-Key` of 1–100 characters, and a Cognito bearer token when authentication is enabled. The example customer ID represents the authenticated subject.

```json
{
  "customerId": "example-customer-sub",
  "productId": 42,
  "quantity": 2
}
```

A successful first request returns `201 Created` with `Location: /api/orders/{id}` and an order body. The response can precede worker confirmation.

```json
{
  "id": "3c4421f7-189e-4f05-8857-2ae42b642377",
  "customerId": "example-customer-sub",
  "productId": 42,
  "quantity": 2,
  "unitPriceCents": 2499,
  "status": "PLACED",
  "createdAt": "2026-12-26T12:00:00Z"
}
```

| Result | Meaning |
| --- | --- |
| `200 OK` | Same customer, idempotency key, product, and quantity return the persisted order in its current state. |
| `400 Bad Request` | Body, quantity, product ID, or idempotency header fails validation. |
| `401 Unauthorized` | Authentication is required and the request lacks a usable access token. |
| `403 Forbidden` | The supplied customer does not match the authenticated JWT subject. |
| `404 Not Found` | The product does not exist. |
| `409 Conflict` | Insufficient stock, a key already assigned to a different order request, or an unresolved concurrent write. |
| `429 Too Many Requests` | The Redis rate limit rejected the request before the idempotency lookup. |

![Sequence diagram for authentication, validation, idempotency, transaction completion and HTTP response](diagrams/checkout-sequence.svg)

[PlantUML source](diagrams/checkout-sequence.puml)

## Fulfillment and downstream responses

![Sequence diagram for outbox publication, SQS, SNS, DynamoDB, SES, and S3 invoice retrieval](diagrams/fulfillment-sequence.svg)

[PlantUML source](diagrams/fulfillment-sequence.puml)

| Request | Response |
| --- | --- |
| `GET /api/orders/{id}` | Returns the current MySQL order and checks customer ownership when authenticated. |
| `GET /api/orders/{id}/timeline` | Returns the DynamoDB projection in event-key order. An existing order can return an empty list while work is pending. |
| `POST /api/orders/{id}/invoice` | Returns `201` with invoice metadata and a location for the URL endpoint, including when it reuses an existing invoice. |
| `GET /api/orders/{id}/invoice-url` | Returns invoice object key, a presigned GET URL, and its expiry. The client fetches JSON directly from S3. |

When Cognito is enabled, the fulfillment routes require a bearer token and check the token subject against the persisted order owner before querying DynamoDB, uploading an invoice, or signing an S3 URL. An authenticated caller who does not own an existing order receives `403 Forbidden`. A missing order returns `404 Not Found`.

MySQL commits and external AWS calls have separate failure boundaries. A partial publish leaves the outbox row pending and can redeliver an event to a destination that already accepted it. Consumers use receipts or stable event keys to handle duplicates. SQS failures remain eligible for retry after the visibility timeout and follow their configured redrive policy. S3 upload precedes the MySQL invoice metadata write, so a failed metadata write can leave an object at the deterministic key.

## Cancellation and expiry

![Sequence diagram for explicit cancellation and scheduled reservation expiry](diagrams/checkout-lifecycle.svg)

[PlantUML source](diagrams/checkout-lifecycle.puml)

Orders start in `PLACED`. The worker can move them to `CONFIRMED`. A customer can cancel a `PLACED` or `CONFIRMED` order, and repeating cancellation returns the already cancelled order without releasing stock again. A scheduled expiry can only move a due `PLACED` order to `EXPIRED`. Confirmation, cancellation, and expiry lock the order row so that concurrent handlers see the persisted state before deciding whether to change it. Cancel and expiry release inventory and write their status event atomically.

## Editing the diagrams

The C4 component diagram uses the built-in C4-PlantUML library. The sequence diagrams use standard PlantUML. Regenerate the GitHub previews from the repository root with PlantUML and Graphviz installed.

```bash
plantuml -tsvg docs/architecture/diagrams/*.puml
```
