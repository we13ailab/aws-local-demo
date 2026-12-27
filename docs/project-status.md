# Project implementation status

**Status date: 2026-12-26**

Phases 0–8 are implemented for the local workflow. The local EKS release now includes end-to-end metrics, logs, and traces through Prometheus, Alloy, Loki, Tempo, and Grafana. Floci provides the AWS-compatible services, including a real local k3s cluster for EKS. No real AWS account or resources were used for this status check.

## Pause and resume

- **Working tree:** Phase 8 and the fulfillment ownership fix are local changes. The last pushed commit is `edc4539` on `origin/main`.
- **Phase 8:** `bash scripts/verify-local-journey.sh` passed twice on separate Compose projects. The final run removed its containers, network, MySQL volume, and built API image. It used the Compose MySQL service, while the Maven suite separately verified Floci RDS.
- **Ownership:** When Cognito is enabled, timeline reads, invoice creation, and invoice URL generation check the persisted order owner. The owner succeeded on all three routes, and another authenticated customer received HTTP 403. Maven verification passed all 28 tests.
- **Deployment:** The last verified local EKS rollout was Phase 7. Phase 8 and the ownership fix were verified in isolated Compose and Maven. The local lab containers are stopped for the pause, with their volumes preserved.
- **Resume here:** Review, commit, and push the local changes. Roll out the updated image to Floci EKS if the running lab should use the ownership fix. Phase 9 AWS work is pending.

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
| 7 observability | Deployed and checked locally | Prometheus reports API and worker scrape targets up; Alloy ships namespace-scoped pod logs to Loki; OpenTelemetry traces are searchable in Tempo; Grafana provisions business, service, and logs/traces dashboards. |
| 8 | Complete locally | An isolated Compose command verifies authenticated checkout, idempotency, stock protection, scheduled fulfillment, DynamoDB timeline, SES capture, S3 invoice download, ownership, and cancellation. |
| 9 | Remaining | Provision and validate real AWS `dev`, `qa`, and `prod`; create the migration branch and complete the AWS cutover runbook. |

## Last verified local EKS deployment

- Dashboard: `http://localhost:18080/dashboard`
- Deployment status API: `http://localhost:18080/dev/dashboard/deployment`
- EKS cluster: `flashsale-local`, status `ACTIVE`
- Namespace and release: `dev` / `flashsale`
- ECR repository: `flashsale/api`
- Image tag: the deploy script generates `phase7-<short commit SHA>` for both workloads.
- Rollout: `flashsale-api` 1/1 ready; `flashsale-worker` 1/1 ready
- Dashboard overview: 19 service cards, including ECR, EKS, and Helm
- Grafana: `http://localhost:3000` (after the deploy script starts its port-forward)
- Grafana dashboards: Business Outcomes, Service Operations, and Logs & Traces
- Prometheus scrape targets: `flashsale-api` and `flashsale-worker`, both `up`
- Loki and Tempo readiness: `ready`; sampled local query returned 164 recent log entries and Tempo search returned traces

The dashboard gets ECR and EKS metadata from Floci and reads Kubernetes deployment state through a namespace-scoped read-only service account. The API and worker use the same image; only the worker runs background polling. The local API uses Floci RDS MySQL and the shared Compose Redis service.

Run `bash scripts/deploy-floci-eks.sh` to build and push the image, create or reuse the local cluster, install the Helm release, wait for all app and observability rollouts, and open dashboard and Grafana port-forwards. The script stores a generated Grafana admin password in ignored, owner-only `.local/grafana-admin-password`; anonymous Grafana access is read-only. When the script uses Floci `test/test` defaults, it provisions a dedicated Floci IAM deployer key and keeps it in ignored, owner-only `.local/floci-eks-credentials.json`. This key is for local EKS authentication only; it is not an AWS credential and must not be copied into AWS environments.

## Verification

The following checks passed on 2026-12-26:

```text
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
  BUILD SUCCESS — 28 tests, 0 failures, 0 errors, 0 skipped

docker compose config -q
bash scripts/verify-local-journey.sh
bash -n scripts/deploy-floci-eks.sh
node --check api/src/main/resources/dashboard/app.js
helm lint helm/flashsale -f helm/flashsale/values-dev.yaml
git diff --check
```

Rendered Helm telemetry YAML and dashboard JSON parsed successfully. The Phase 7 live checks confirmed Grafana health, all three provisioned data sources, both Prometheus scrape targets up, Loki and Tempo ready, and log and trace data returned. The test databases and local lab containers were stopped for the pause.

## Remaining work and limits

- AWS ECR/EKS IAM, VPC/subnets, security groups, workload identity, managed secrets, ingress, and real image-pull behavior are not validated against AWS.
- QA and prod Helm values exist but have not been deployed.
- Local telemetry data is ephemeral; the observability pod uses `emptyDir`. AWS managed-service metrics and durable production telemetry still need an AWS-specific rollout.
- Phase 9 AWS provisioning, CI image publishing, migration, and production cutover remain future work.
