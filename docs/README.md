# Flash-sale platform: implementation plan

Phases 0–6 have local application code and integration tests. AWS CLI commands below exercise Floci directly once it is running; `/dev/probes/**` and `/dev/dashboard/**` APIs plus the `/dashboard` UI are implemented and mapped only in the `local` profile. Phases 7–9 remain planned; AWS infrastructure setup for Phases 5–6 remains deployment work.

## Use case

Customers browse products and place orders during a flash sale. MySQL holds products, stock, and orders. Redis accelerates reads and limits request bursts. An outbox publishes order work to SQS. Workers update orders, publish status through SNS, and write a customer timeline to DynamoDB. S3 stores invoices and product images. SES sends email. EventBridge handles scheduled expiry and housekeeping. Cognito authenticates customers. Secrets Manager stores credentials, SSM stores non-secret parameters, and KMS manages encryption keys. IAM and STS model workload access. CloudWatch receives logs and metrics. API Gateway is an optional HTTP entry point. ECR stores images; Floci EKS and Helm deploy them.

## Local prerequisites and common setup

Install Docker, AWS CLI v2, Java 21, Maven or the future Maven wrapper, `curl`, `kubectl`, and Helm. `jq` is used in a few examples. Run Floci with Docker access for RDS, ECR, and EKS:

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
| 7 | ECR, real Floci EKS, Helm | deployed API and workers |
| 8 | Automated isolated and full journey tests | clean checkout end-to-end run |
| 9 | `release/aws-migration` branch and AWS migration runbook | real `dev`, then `qa`, then `prod` validation |

## Service guides

| Application and data | AWS application services | Platform and operations |
| --- | --- | --- |
| [Spring Boot](services/spring-boot.md), [Swagger](services/swagger.md), [MySQL](services/mysql.md), [Redis](services/redis.md) | [SQS](services/sqs.md), [SNS](services/sns.md), [DynamoDB](services/dynamodb.md), [S3](services/s3.md), [SES](services/ses.md), [EventBridge](services/eventbridge.md), [Cognito](services/cognito.md) | [RDS](services/rds.md), [Secrets Manager](services/secrets-manager.md), [SSM](services/ssm.md), [KMS](services/kms.md), [IAM and STS](services/iam-sts.md), [CloudWatch](services/cloudwatch.md), [API Gateway](services/api-gateway.md), [ECR](services/ecr.md), [EKS](services/eks.md), [Helm](services/helm.md) |

Use the [Floci dashboard](services/floci-dashboard.md) to inspect local resources. See [profiles and namespaces](environments.md) for `local`, `dev`, `qa`, and `prod`, and [migration to AWS](migration-to-aws.md) for the final branch and cloud cutover steps. The mandatory coding and architecture rules for all contributors and agents are in [technical requirements](tech-requirements.md).

The implemented API walkthroughs are [Phase 0–1](phase-01.md), [Phase 2](phase-02.md), the [service guides](services/), and the [local dashboard guide](services/floci-dashboard.md). The interactive `/dashboard` and the `postman/` collection exercise the local Phase 3–6 workflow; order API requests use Cognito bearer tokens.

## End-to-end journey to implement

The journey is implemented for local Floci and covered by Floci integration tests; later phases extend it to Floci RDS and Helm on Floci EKS.

1. Create a product and add 10 units.
2. Place an order with an idempotency key; repeat the request and receive the same order.
3. Verify the SQS worker advances the order and stock is reserved once.
4. Verify SNS delivers the status event; DynamoDB shows the timeline.
5. Verify the invoice object exists in S3 and SES records an email.
6. Repeat the journey against Floci RDS, then against the Helm deployment on Floci EKS.

These final commands become runnable after the matching phases:

```bash
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./mvnw -pl api -am verify
./scripts/smoke-isolated.sh
./scripts/e2e.sh
helm test flashsale --namespace dev --logs
```

## Sources

- [Floci service catalog](https://github.com/floci-io/floci/blob/main/docs/services/index.md)
- [Floci Docker Compose setup](https://github.com/floci-io/floci/blob/main/docs/configuration/docker-compose.md)
- [Spring Boot 4 documentation](https://docs.spring.io/spring-boot/4.0/)
- [springdoc compatibility matrix](https://springdoc.org/faq.html)
