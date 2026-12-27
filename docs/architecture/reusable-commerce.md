# Reusable commerce architecture

The application keeps flash sale as its runnable example while moving campaign rules behind a checkout policy. `commerce-core` is a Java-only Maven module with no Spring, AWS, Redis, or database dependency. The Spring Boot application selects a policy and adapts its neutral rejection types into HTTP errors. Catalog, stock reservation, idempotency, order state, and outbox persistence remain in the application adapter.

## Current boundary

`OrderService` orchestrates rate limiting, idempotency, post-commit effects, and the transactional order worker. For a new order, it calls the `CheckoutPolicy` interface from `commerce-core` with a `CheckoutCommand`. The default `standard` policy checks basic purchase invariants. The application-level `flash-sale` policy adds the campaign window and maximum quantity per order. Neither policy owns stock changes, persistence, or messaging. Idempotent replays are resolved before campaign checks so a later retry can still return an already-created order after a sale closes.

```text
HTTP request -> OrderService -> CheckoutPolicy
                           -> OrderTransactionService -> JPA repositories / MySQL
                           -> optional Redis and outbox workers
```

This keeps campaign limits out of the shared checkout orchestration without changing the existing HTTP order contract or database schema. A separate application can depend on `commerce-core` and supply its own policy without depending on the flash-sale implementation.

## Configure the example

The shared default is standard commerce. The local profile selects flash sale for the existing demo. Override the policy and optional campaign window with environment variables:

```bash
./mvnw -pl api -am package
SPRING_PROFILES_ACTIVE=local COMMERCE_CHECKOUT_POLICY=standard java -jar api/target/api-0.1.0-SNAPSHOT.jar
SPRING_PROFILES_ACTIVE=local COMMERCE_CHECKOUT_POLICY=flash-sale FLASH_SALE_MAX_QUANTITY_PER_ORDER=5 FLASH_SALE_STARTS_AT=2026-12-27T10:00:00Z FLASH_SALE_ENDS_AT=2026-12-27T12:00:00Z java -jar api/target/api-0.1.0-SNAPSHOT.jar
```

The campaign start and end are optional. When set, the start is inclusive and the end is exclusive. The limit is per request; campaign-wide customer limits need persistent campaign/customer reservation records before they can be enforced safely under concurrency.

## Extension points

Add policies for requirements that differ by workflow, such as customer eligibility, pricing, or reservation duration. Keep each policy small and inject it into the application service. Add application ports when a use case needs a new persistence or external-service capability, then implement the port in an adapter. Do not put those rules into controllers, AWS clients, or JPA entities.

For a multi-item checkout, introduce order lines and a versioned Flyway migration, then reserve every line in one transaction. That is a future model change: the current API and schema intentionally represent one product per order. Payment processing and campaign-wide quotas are also outside the current implementation.

## Verification

`CheckoutPolicyTest` covers standard checkout, quantity caps, and campaign boundaries with a fixed clock. `OrderFlowTest` continues to cover the same idempotency, stock, cancellation, and outbox behavior through the standard policy.
