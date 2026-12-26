# IAM and STS

**Phase 5.** Define separate API, order worker, and notification worker roles with only their required S3, SQS, SNS, DynamoDB, SES, and secret actions. STS identifies the current principal. Local dummy keys are never used in AWS; EKS workloads receive role credentials through an AWS-supported workload identity mechanism.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" sts get-caller-identity
aws --endpoint-url "$FLOCI_URL" iam create-role --role-name flashsale-order-worker \
  --assume-role-policy-document '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"eks.amazonaws.com"},"Action":"sts:AssumeRole"}]}'
aws --endpoint-url "$FLOCI_URL" iam get-role --role-name flashsale-order-worker
```

The role above checks IAM CRUD only. Production workload trust and permissions will be defined in infrastructure code using the chosen EKS identity integration. [Floci IAM](https://github.com/floci-io/floci/blob/main/docs/services/iam.md)
