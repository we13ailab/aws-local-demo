# Swagger / OpenAPI

**Phase 0.** springdoc OpenAPI 3.x is installed. Product, inventory, and order endpoints are generated in the API contract. Swagger UI and `/v3/api-docs` are enabled in `local`, `dev`, `qa`, and `test`, and disabled in `prod`. Response examples and future local diagnostic endpoints will be added with their phases; `/dev` endpoints will be limited to the `local` profile.

**Check:**

```bash
curl -fsS http://localhost:8080/v3/api-docs | jq '.paths | keys'
curl -I http://localhost:8080/swagger-ui.html
```

The UI will be at `http://localhost:8080/swagger-ui.html`. [springdoc compatibility](https://springdoc.org/faq.html)
