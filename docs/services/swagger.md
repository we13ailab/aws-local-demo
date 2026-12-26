# Swagger / OpenAPI

**Phase 0.** Use springdoc OpenAPI 3.x, which supports Spring Boot 4. Document request schemas, response examples, errors, idempotency headers, and local diagnostic endpoints. Keep `/dev` endpoints under the `local` profile only.

**Planned check:**

```bash
curl -fsS http://localhost:8080/v3/api-docs | jq '.paths | keys'
curl -I http://localhost:8080/swagger-ui.html
```

The UI will be at `http://localhost:8080/swagger-ui.html`. [springdoc compatibility](https://springdoc.org/faq.html)
