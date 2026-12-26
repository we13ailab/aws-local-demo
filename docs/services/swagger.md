# Swagger / OpenAPI

**Implemented for Phases 0–6.** springdoc OpenAPI 3.x generates the contract from annotated controllers. Swagger UI and `/v3/api-docs` are enabled in `local`, `dev`, `qa`, and `test`, and disabled in `prod`. Order operations advertise Cognito bearer authentication. The contract includes:

- Catalog and inventory: products, stock adjustments.
- Orders: create (with `Idempotency-Key`), get, cancel.
- Fulfillment: timeline, invoice creation, presigned invoice URL.
- Local diagnostics only in the `local` profile: `/dev/probes/**` (Redis, SQS, DLQ redrive, SNS, platform services, CloudWatch Logs) and `/dev/dashboard/**` (dashboard overview, activity, service inspection/probes, worker triggers, order journey). These paths are absent from the OpenAPI document in non-`local` profiles.

`OpenApiConfiguration` supplies API metadata, and controllers use `@Tag`, `@Operation`, `@Parameter`, and `@ApiResponses` with `ProblemDetail` error schemas.

## Check

```bash
curl -fsS http://localhost:8080/v3/api-docs | jq '.paths | keys'
curl -fsS http://localhost:8080/v3/api-docs | jq '.paths["/api/orders/{id}/timeline"]'
curl -I http://localhost:8080/swagger-ui.html
```

The UI is at `http://localhost:8080/swagger-ui.html`.

## Postman collection

Import [`postman/FlashSale-Local.postman_collection.json`](../../postman/FlashSale-Local.postman_collection.json) and [`postman/FlashSale-Local.postman_environment.json`](../../postman/FlashSale-Local.postman_environment.json). Set `accessToken` and `customerId` to a Cognito access token and its `sub` claim before running order requests. The collection covers public APIs, local probes, and dashboard backend actions.

[springdoc compatibility](https://springdoc.org/faq.html)
