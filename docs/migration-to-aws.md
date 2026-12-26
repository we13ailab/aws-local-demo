# Migration from local Floci to AWS

**Final phase (Phase 9).** Create a dedicated `release/aws-migration` branch after the local end-to-end flow and Helm deployment pass. This runbook is the review checklist for that branch. The local application and Phase 7 Helm deployment now exist; update this runbook with reviewed AWS resource names and CI commands as that migration work is implemented.

```bash
git switch -c release/aws-migration
git status --short
```

The branch command remains **planned**. The repository contains local implementations through Phase 7, including Floci service integration, ECR image publishing, Floci EKS, Helm deployment, and interactive rollout visibility. The AWS infrastructure, CI publication, workload identity, and real AWS checks described below remain migration work. See the [project status](project-status.md) for current verification results.

## Is it only configuration changes?

No. Endpoint URLs and profile values change, but a real deployment also needs infrastructure, permissions, networking, secrets, data movement, security settings, delivery pipelines, and AWS validation. Local emulator behavior does not prove every AWS integration or permission. Keep business logic portable, then test the real integration points before cutover.

## Migration steps

1. **Set up accounts and regions.** Use separate AWS accounts for `dev`, `qa`, and `prod` where possible. Set budgets, tagging, audit logging, and deployment roles. Keep the matching Kubernetes namespace in each target cluster; do not rely on namespace separation alone for production isolation.
2. **Define infrastructure as code.** Provision VPC, private subnets, routing, security groups, RDS MySQL, managed Redis, SQS queues and DLQs, SNS topics and subscriptions, DynamoDB tables, S3 buckets, SES identities, Cognito user pools, Secrets Manager secrets, SSM parameters, KMS keys where required, ECR repositories, EKS clusters, IAM roles, and CloudWatch resources. Add EventBridge rules and API Gateway when their phases are used. Review the plan before applying it.
3. **Replace local identity.** Remove dummy credentials and Floci endpoint overrides. Configure EKS Pod Identity or IRSA for each workload. Write least-privilege policies and verify identity with STS from the deployed pods. Restrict KMS and secret access.
4. **Connect private networking.** Put RDS and Redis in private subnets. Configure EKS to reach them and AWS APIs through appropriate routing or VPC endpoints. Use TLS for database, cache where supported, and public ingress. Configure DNS, certificates, ingress or load balancer, and API Gateway integration if selected.
5. **Prepare data.** Apply Flyway schema migrations to each RDS database. Move any local seed or test data only if explicitly needed. For a real production cutover, plan a backup, export/import or replication method, integrity checks, and a rollback point. Rebuild the DynamoDB timeline projection from durable order events if necessary. Move S3 objects with a controlled sync and verify counts and checksums.
6. **Deploy immutable images.** Build once in CI, scan the images, push to AWS ECR, and deploy the same image digest through Helm to `dev`, then `qa`, then `prod`. Use environment-specific values files and set `SPRING_PROFILES_ACTIVE` to the namespace's profile. Provide secret references, not secret values, in charts.
7. **Validate real integrations.** Run isolated checks for RDS, Redis, SQS/DLQ, SNS fanout, DynamoDB, S3 presigned URLs, SES, Cognito JWT validation, Secrets Manager, SSM, KMS, IAM/STS, CloudWatch, and EKS image pulls. Test a complete order, a duplicate request, a worker crash/retry, an exhausted stock case, and an unavailable dependency. Confirm alarms and dashboards.
8. **Cut over and watch.** Promote only after `dev` and `qa` pass. Take a database backup, deploy `prod`, run smoke tests, shift traffic gradually, and watch errors, latency, queue age, DLQs, stock consistency, and database load. Keep the previous image digest and Helm revision available for rollback. Database schema changes must be backward compatible during the rollback window.

## Service substitutions

| Local | AWS target | Additional work |
| --- | --- | --- |
| Docker MySQL / Floci RDS | RDS MySQL | backups, TLS, subnet group, sizing, migrations |
| Docker Redis | ElastiCache for Redis or Valkey | network, auth, eviction and failover settings |
| Floci SQS/SNS/EventBridge | AWS SQS/SNS/EventBridge | policies, DLQs, delivery retries, quotas |
| Floci DynamoDB | DynamoDB | capacity mode, PITR, TTL and indexes |
| Floci S3 | S3 | encryption, block public access, lifecycle, CORS if needed |
| Floci SES | SES | domain verification, sandbox exit, deliverability |
| Floci Secrets Manager/IAM | AWS Secrets Manager/IAM | rotation and least privilege |
| Floci SSM/KMS/Cognito | AWS SSM/KMS/Cognito | parameter paths, key policies, issuer and token validation |
| Floci CloudWatch | CloudWatch | EKS log agent, metrics, retention and alarms |
| Floci ECR/EKS | AWS ECR/EKS | node capacity, image pull auth, ingress, autoscaling |

## Planned commands on the branch

```bash
./mvnw verify
helm lint ./helm/flashsale
kubectl config current-context
helm upgrade --install flashsale ./helm/flashsale -n dev --create-namespace -f helm/flashsale/values-dev.yaml
kubectl -n dev rollout status deployment/flashsale-api
helm test flashsale -n dev --logs
./scripts/e2e.sh --profile dev
```

The local Phase 7 path is `scripts/deploy-floci-eks.sh`. AWS infrastructure code, a CI workflow, and environment-specific smoke scripts are still needed before running the QA and prod equivalents. Promotion to production will be an explicit release step, with the infrastructure plan, image digest, migration status, and rollback command recorded in the branch's review.
