# Amazon Cognito

**Phase 6.** Give customers a user pool and protect order APIs with JWT validation. Keep local diagnostic endpoints restricted to the `local` profile. Authorization checks ensure a customer can read only their own orders.

**Isolated Floci check:**

```bash
POOL_ID=$(aws --endpoint-url "$FLOCI_URL" cognito-idp create-user-pool \
  --pool-name flashsale-local --query UserPool.Id --output text)
CLIENT_ID=$(aws --endpoint-url "$FLOCI_URL" cognito-idp create-user-pool-client \
  --user-pool-id "$POOL_ID" --client-name flashsale-web \
  --query UserPoolClient.ClientId --output text)
aws --endpoint-url "$FLOCI_URL" cognito-idp describe-user-pool-client \
  --user-pool-id "$POOL_ID" --client-id "$CLIENT_ID"
```

**Planned API checks:** unauthenticated `GET /api/orders/{id}` returns 401; a customer token can read its own order and receives 403 for another customer's order. Validate token issuer and signing keys again on real AWS. [Floci Cognito](https://github.com/floci-io/floci/blob/main/docs/services/cognito.md)
