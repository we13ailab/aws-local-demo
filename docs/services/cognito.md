# Amazon Cognito

**Phase 6 — order API authentication implemented.** The local profile provisions a Cognito user pool and public app client in Floci. Spring Security validates RS256 JWT signatures using the pool JWKS and checks issuer, expiry, access-token use, and app-client ID. All `/api/orders/**` routes require a bearer access token when Cognito is enabled. The token subject must match the submitted customer ID. Order lookup, cancellation, timeline reads, invoice creation, and invoice URL generation enforce ownership. An authenticated caller receives a `403` ProblemDetail for another customer’s order. Local `/dev/**` diagnostics remain local-profile-only and unauthenticated. Non-local profiles require `COGNITO_USER_POOL_ID` and `COGNITO_APP_CLIENT_ID` and do not provision user pools.

The app provisions the default local pool and app client at startup. Reuse those resources for manual checks rather than creating additional pools:

```bash
POOL_ID=$(aws --endpoint-url "$FLOCI_URL" cognito-idp list-user-pools --max-results 60 \
  --query "UserPools[?Name=='flashsale-local'].Id | [0]" --output text)
CLIENT_ID=$(aws --endpoint-url "$FLOCI_URL" cognito-idp list-user-pool-clients \
  --user-pool-id "$POOL_ID" --max-results 60 \
  --query "UserPoolClients[?ClientName=='flashsale-local-client'].ClientId | [0]" --output text)
aws --endpoint-url "$FLOCI_URL" cognito-idp describe-user-pool-client \
  --user-pool-id "$POOL_ID" --client-id "$CLIENT_ID"
```

Create and confirm a local user, then get an access token:

```bash
aws --endpoint-url "$FLOCI_URL" cognito-idp sign-up --client-id "$CLIENT_ID" \
  --username buyer@example.test --password 'Strong-demo-Password-123!' \
  --user-attributes Name=email,Value=buyer@example.test
aws --endpoint-url "$FLOCI_URL" cognito-idp admin-confirm-sign-up \
  --user-pool-id "$POOL_ID" --username buyer@example.test
TOKEN=$(aws --endpoint-url "$FLOCI_URL" cognito-idp initiate-auth \
  --client-id "$CLIENT_ID" --auth-flow USER_PASSWORD_AUTH \
  --auth-parameters USERNAME=buyer@example.test,PASSWORD='Strong-demo-Password-123!' \
  --query AuthenticationResult.AccessToken --output text)
curl -i http://localhost:8080/api/orders/<orderId> -H "Authorization: Bearer $TOKEN"
```

`Phase6IntegrationTest` checks missing-token 401, successful owner reads, 403 for another customer, and Floci JWKS validation. Verify issuer settings and signing-key rotation again against the target AWS user pool. [Floci Cognito](https://github.com/floci-io/floci/blob/main/docs/services/cognito.md)
