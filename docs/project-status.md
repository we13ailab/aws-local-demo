# Project implementation status

**Status date: 2026-12-26**

Phases 0–7 are implemented and exercised locally. Floci provides the AWS-compatible services, including a real local k3s cluster for EKS. No real AWS account or resources were used for this status check.

## Phase status

| Phase | Status | Implemented scope and evidence |
| --- | --- | --- |
| 0 | Complete | Java 21 / Spring Boot API, Compose, health and error contracts, Swagger/OpenAPI, virtual-thread execution, structured logs. |
| 1 | Complete | Product, inventory, orders, MySQL, Spring Data JPA, Flyway, idempotency and stock concurrency controls. |
| 2 | Complete | Redis product cache, reservation leases, rate limiting, Resilience4j fallbacks. |
| 3 | Complete | Transactional outbox, SQS queues and DLQ, idempotent workers and probes. |
| 4 | Complete | SNS fanout, DynamoDB order timeline, S3 invoices and presigned downloads, SES notifications. |
| 5 | Complete locally | Floci RDS MySQL datasource, Secrets Manager, SSM, KMS, IAM and STS probes. |
| 6 | Complete locally | EventBridge reservation expiry, CloudWatch Logs probe, Cognito user/token flow and dashboard controls. API Gateway remains optional. |
| 7 | Deployed locally | Floci ECR, real Floci EKS/k3s, Helm API and worker workloads, and live dashboard deployment status. |
| 8 | Remaining | Automate a clean-checkout, isolated and complete end-to-end run. Current unit, HTTP, Floci integration, and MySQL concurrency tests run under Maven verify. |
| 9 | Remaining | Provision and validate real AWS `dev`, `qa`, and `prod`; create the migration branch and complete the AWS cutover runbook. |

## Current local deployment

- Dashboard: `http://localhost:18080/dashboard`
- Deployment status API: `http://localhost:18080/dev/dashboard/deployment`
- EKS cluster: `flashsale-local`, status `ACTIVE`
- Namespace and release: `dev` / `flashsale`
- ECR repository: `flashsale/api`
- Image deployed to both workloads: `phase7-dee5947-dirty`
- Rollout: `flashsale-api` 1/1 ready; `flashsale-worker` 1/1 ready
- Dashboard overview: 19 service cards, including ECR, EKS, and Helm

The dashboard gets ECR and EKS metadata from Floci and reads Kubernetes deployment state through a namespace-scoped read-only service account. The API and worker use the same image; only the worker runs background polling. The local API uses Floci RDS MySQL and the shared Compose Redis service.

Run `bash scripts/deploy-floci-eks.sh` to build and push the image, create or reuse the local cluster, install the Helm release, wait for both rollouts, and open the dashboard port-forward. When the script uses Floci `test/test` defaults, it provisions a dedicated Floci IAM deployer key and keeps it in ignored, owner-only `.local/floci-eks-credentials.json`. This key is for local EKS authentication only; it is not an AWS credential and must not be copied into AWS environments.

## Verification

The following checks passed on 2026-12-26:

```text
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
  BUILD SUCCESS — 28 tests, 0 failures, 0 errors, 0 skipped

docker compose config -q
bash -n scripts/deploy-floci-eks.sh
node --check api/src/main/resources/dashboard/app.js
helm lint helm/flashsale -f helm/flashsale/values-dev.yaml
git diff --check
```

The live deployment endpoint reported an active cluster, a readable ECR image digest, and both deployments ready at their desired replica counts. The extra RDS container created by verification was stopped afterward; the app database and required local services remain running.

## Remaining work and limits

- AWS ECR/EKS IAM, VPC/subnets, security groups, workload identity, managed secrets, ingress, and real image-pull behavior are not validated against AWS.
- QA and prod Helm values exist but have not been deployed.
- The full clean-checkout order journey is not yet an automated Phase 8 command.
- Phase 9 AWS provisioning, CI image publishing, migration, and production cutover remain future work.
