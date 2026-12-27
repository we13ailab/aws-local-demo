# Flash-sale platform: implementation and status

Phases 0–8 are implemented for the local workflow. The `local` profile provisions and exercises AWS-compatible services through Floci; the `/dashboard` UI shows service controls for Phases 0–6 and live ECR/EKS/Helm rollout status for Phase 7. The Floci EKS release includes a local Prometheus, Loki, Tempo, Alloy, and Grafana stack for metrics, logs, and traces. Local diagnostic APIs and the dashboard are mapped only in the `local` profile. AWS-specific infrastructure and identity setup remains deployment work. See the dated [implementation status](project-status.md) for the current cluster, image, rollout, and verification results.

## Use case

Customers browse products and place orders during a flash sale. MySQL holds products, stock, and orders. Redis accelerates reads and limits request bursts. An outbox publishes order work to SQS. Workers update orders, publish status through SNS, and write a customer timeline to DynamoDB. S3 stores invoices and product images. SES sends email. EventBridge handles scheduled expiry and housekeeping. Cognito authenticates customers. Secrets Manager stores credentials, SSM stores non-secret parameters, and KMS manages encryption keys. IAM and STS model workload access. CloudWatch receives logs and metrics. API Gateway is an optional HTTP entry point. ECR stores images; Floci EKS and Helm deploy them.

## Local prerequisites and common setup

Install Docker, AWS CLI v2, Java 21, the Maven wrapper, `curl`, `kubectl`, Helm, and `jq`. Run Floci with Docker access for RDS, ECR, and real local EKS (k3s):

```bash
docker run -d --name floci -p 4566:4566 -p 7001-7099:7001-7099 \
  -v /var/run/docker.sock:/var/run/docker.sock floci/floci:latest
export FLOCI_URL=http://localhost:4566
export AWS_ACCESS_KEY_ID=test AWS_SECRET_ACCESS_KEY=test AWS_DEFAULT_REGION=us-east-1 AWS_PAGER=""
aws --endpoint-url "$FLOCI_URL" sts get-caller-identity
```

Commands assume a Unix shell and the exports above. `compose.yaml` puts the application and Floci on one network, sets `FLOCI_HOSTNAME=floci`, and uses `http://floci:4566` from application containers. Pin image and dependency versions during implementation. Floci RDS needs the published proxy port range; ECR uses 4566; EKS publishes its own Kubernetes API port.

## Phases

| Phase | Deliverable | Primary checks |
| --- | --- | --- |
| 0 | Java 21, Spring Boot 4.x, Swagger, Compose, health | implemented; API, error-contract, async/virtual-thread, and OpenAPI tests pass |
| 1 | Product, inventory, order, MySQL migrations, Spring Data JPA | implemented; stock, idempotency, and MySQL concurrency tests pass |
| 2 | Redis cache, reservation leases, rate limits, Resilience4j | implemented; hit, miss, TTL, throttling, and circuit-breaker tests pass |
| 3 | SQS, outbox, worker, DLQ | implemented; outbox publish, worker idempotency, probe, DLQ redrive, and Floci integration tests pass |
| 4 | SNS, DynamoDB, S3, SES | implemented; SNS fanout, DynamoDB timeline, S3 invoice presign, SES email, and Floci integration tests pass |
| 5 | Floci RDS, Secrets Manager, SSM, KMS, IAM/STS | implemented locally; Floci datasource and migration integration tests pass |
| 6 | EventBridge, CloudWatch, Cognito, optional API Gateway | implemented locally; expiry, logs, JWT ownership, and Floci integration tests pass; API Gateway remains optional |
| 7 | ECR, real Floci EKS, Helm, Grafana observability | deployed and verified locally; Prometheus, Loki, Tempo, Alloy, Grafana, API, and worker ready; AWS EKS remains a cloud migration check |
| 8 | Automated isolated and full journey tests | `bash scripts/verify-local-journey.sh` checks the authenticated order flow, SQS/SNS fulfillment, DynamoDB, SES, and the S3 invoice download in a temporary Compose project |
| 9 | `release/aws-migration` branch and AWS migration runbook | remaining: real AWS `dev`, `qa`, and `prod` validation |

## Service guides

| Application and data | AWS application services | Platform and operations |
| --- | --- | --- |
| [Spring Boot](services/spring-boot.md), [Swagger](services/swagger.md), [MySQL](services/mysql.md), [Redis](services/redis.md) | [SQS](services/sqs.md), [SNS](services/sns.md), [DynamoDB](services/dynamodb.md), [S3](services/s3.md), [SES](services/ses.md), [EventBridge](services/eventbridge.md), [Cognito](services/cognito.md) | [RDS](services/rds.md), [Secrets Manager](services/secrets-manager.md), [SSM](services/ssm.md), [KMS](services/kms.md), [IAM and STS](services/iam-sts.md), [CloudWatch](services/cloudwatch.md), [API Gateway](services/api-gateway.md), [ECR](services/ecr.md), [EKS](services/eks.md), [Helm](services/helm.md) |

The application keeps the flash-sale flow as an example and supports a standard checkout policy. See the [reusable commerce design](architecture/reusable-commerce.md) for the policy boundary, configuration, and current model limits.

Use the [Floci dashboard](services/floci-dashboard.md) to inspect local resources and [observability guide](services/observability.md) for Grafana dashboards and telemetry. See [profiles and namespaces](environments.md) for `local`, `dev`, `qa`, and `prod`, and [migration to AWS](migration-to-aws.md) for the final branch and cloud cutover steps. The mandatory coding and architecture rules for all contributors and agents are in [technical requirements](tech-requirements.md).

The implemented API walkthroughs are [Phase 0–1](phase-01.md), [Phase 2](phase-02.md), the [service guides](services/), and the [local dashboard guide](services/floci-dashboard.md). The interactive `/dashboard` and the `postman/` collection exercise service workflows through Phase 6 and show the Phase 7 ECR/EKS/Helm rollout; order API requests use Cognito bearer tokens. The Overview includes 19 service cards, including ECR, EKS, and Helm.

## End-to-end journey to implement

The journey is implemented for local Floci and covered by Floci integration tests. Phase 7 deploys the same API and worker image to Helm on Floci EKS, with Floci RDS and Redis reachable over the shared Docker network.

1. Create a product and add 10 units.
2. Place an order with an idempotency key; repeat the request and receive the same order.
3. Verify the SQS worker advances the order and stock is reserved once.
4. Verify SNS delivers the status event; DynamoDB shows the timeline.
5. Verify the invoice object exists in S3 and SES records an email.
6. Repeat the journey against Floci RDS, then against the Helm deployment on Floci EKS.

Run the required verification and local Phase 7 deployment with:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
./scripts/deploy-floci-eks.sh
kubectl -n dev get deployments,pods
curl -fsS http://localhost:18080/dev/dashboard/deployment | jq
```

## Sources

- [Floci service catalog](https://github.com/floci-io/floci/blob/main/docs/services/index.md)
- [Floci Docker Compose setup](https://github.com/floci-io/floci/blob/main/docs/configuration/docker-compose.md)
- [Spring Boot 4 documentation](https://docs.spring.io/spring-boot/4.0/)
- [springdoc compatibility matrix](https://springdoc.org/faq.html)
