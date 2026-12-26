# Amazon API Gateway (optional)

**Phase 6.** Optional public HTTP front door for the order API. The initial local and EKS checks use a direct port forward; add API Gateway only after the API and ingress contract are stable. In AWS, choose an integration appropriate to the EKS ingress or load balancer and define auth and throttling explicitly.

**Isolated Floci control-plane check:**

```bash
aws --endpoint-url "$FLOCI_URL" apigateway create-rest-api --name flashsale-api
aws --endpoint-url "$FLOCI_URL" apigateway get-rest-apis
```

**Integrated check after an HTTP integration is provisioned:** call the API through the generated gateway URL and compare it with the direct API response. [Floci API Gateway](https://github.com/floci-io/floci/blob/main/docs/services/api-gateway.md)
