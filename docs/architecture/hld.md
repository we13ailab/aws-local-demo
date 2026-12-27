# High-Level Design

FlashSale is a local lab for running a flash sale from product setup through checkout and fulfillment. Java 21 and Spring Boot serve the application. Docker Compose runs the local dependencies, and Floci provides AWS-compatible endpoints. The Phase 7 workflow also deploys the API and worker to a local k3s cluster managed by Floci EKS.

## System context

![C4 system context for customers, lab operators, FlashSale, Cognito, and SES](diagrams/system-context.svg)

[PlantUML source](diagrams/system-context.puml)

A customer uses the public API to browse products, place orders, and retrieve their status. A lab operator uses the interactive dashboard, Swagger, or Postman to exercise the system. The local dashboard can orchestrate a sample order and inspect the resources used in each step. Cognito provides customer identity, and SES receives status notifications.

## Container design

![C4 container view of the API, worker, stores, Floci services, and observability](diagrams/containers.svg)

[PlantUML source](diagrams/containers.puml)

| Component | Responsibility |
| --- | --- |
| Spring Boot API | Serves catalog, inventory, checkout, and fulfillment routes. Spring MVC maps HTTP requests to application services, Actuator exposes health and metrics, and the local profile exposes Swagger and the inspection dashboard. |
| `commerce-core` | Framework-free Java module containing the checkout command, policy contract, standard policy, and neutral rejection types. The API module supplies the flash-sale policy and maps rule failures to HTTP responses. |
| Spring Boot worker | Uses the same container image as the API. In Helm, only the worker runs scheduled outbox publication and queue polling. It confirms orders, maintains downstream projections, sends notifications, and processes expiry ticks. |
| MySQL and Flyway | MySQL owns stock, order states, idempotency keys, outbox events, worker receipts, and invoice references. Flyway applies versioned schema migrations before application traffic is served. |
| Redis | Speeds up catalog reads, tracks short-lived reservation leases, and limits bursts of order requests. MySQL transactions enforce stock and order correctness. Resilience4j provides fallbacks when Redis is unavailable. |
| Floci | Emulates AWS service APIs and supplies the local console for resource inspection. Its RDS integration runs a MySQL container, and its EKS integration runs a real local k3s cluster. |

## AWS-compatible services

| Service | What it does in this project |
| --- | --- |
| [RDS](../services/rds.md) | Provisions and discovers the local MySQL instance. The API and worker use its endpoint with Spring Data JPA. |
| [SQS](../services/sqs.md) | Buffers order jobs, status projection jobs, notifications, and expiry ticks. Visibility timeouts permit retries. Configured dead-letter queues hold repeatedly failing messages for inspection and redrive. |
| [SNS](../services/sns.md) | Publishes each status event to an order topic and fans it out to separate timeline and notification queues. Each consumer can retry independently. |
| [DynamoDB](../services/dynamodb.md) | Stores the derived timeline by order ID and event key. Ordered reads support the customer timeline endpoint and dashboard. |
| [S3](../services/s3.md) | Holds private invoice JSON under a deterministic object key. A short-lived presigned URL lets the client download the object directly. |
| [SES](../services/ses.md) | Accepts order status emails. Floci captures sent emails for inspection in the local workflow. |
| [EventBridge](../services/eventbridge.md) | Sends scheduled expiry ticks to SQS. The worker uses MySQL deadlines to find stale `PLACED` reservations and release stock. |
| [Cognito](../services/cognito.md) | Issues customer access tokens. The API validates JWT signature, issuer, token use, and configured app client for protected routes. |
| [Secrets Manager](../services/secrets-manager.md) | Stores local database and signing secret records. The RDS datasource reads database credentials through the application configuration. Probes report metadata and read status. |
| [SSM Parameter Store](../services/ssm.md) | Stores non-secret application parameters. Local probes demonstrate writing and retrieving configuration. |
| [KMS](../services/kms.md) | Exercises the configured key alias through an encryption round trip and an SSE-KMS S3 probe. |
| [IAM and STS](../services/iam-sts.md) | IAM models application roles and policies. STS checks caller identity. The host deploy script uses a dedicated local IAM key for EKS authentication. |
| [CloudWatch Logs](../services/cloudwatch.md) | A local probe writes a sample structured event into Floci CloudWatch Logs. Continuous application logs are collected into Loki in the EKS workflow. |
| [ECR](../services/ecr.md) | Holds the tagged application image. The deployment dashboard shows the repository, image tag, and digest. |
| [EKS](../services/eks.md) | Hosts the API, worker, log collector, and observability deployments on local k3s. |
| [API Gateway](../services/api-gateway.md) | Optional entry point in the project plan. The current local lab reaches Spring Boot directly through Compose or a Kubernetes port forward. |

## Deployment and observability

![Local Docker and Kubernetes deployment, image publishing, and all telemetry paths](diagrams/deployment.svg)

[PlantUML source](diagrams/deployment.puml)

[Helm](../services/helm.md) configures the API and worker deployments, cluster services, readiness probes, and namespace-scoped access for the deployment dashboard. It also installs the local telemetry components when the Floci values are used.

| Telemetry component | Responsibility |
| --- | --- |
| Micrometer and Actuator | Expose API and worker counters, HTTP measurements, JVM and database pool metrics over the Prometheus endpoint. |
| Prometheus | Scrapes and stores metrics from both workloads. Grafana uses those time series for order outcomes, worker throughput, outbox publishing, and service operation views. |
| Alloy and Loki | Alloy tails structured pod logs through the Kubernetes API. Loki stores and queries the logs by workload and namespace. |
| OpenTelemetry and Tempo | Spring exports sampled spans to Tempo over OTLP/HTTP. Tempo stores and searches traces. |
| Grafana | Provides provisioned Business Outcomes, Service Operations, and Logs & Traces dashboards with Prometheus, Loki, and Tempo data sources. The interactive dashboard links to Grafana. |

Telemetry storage is local and ephemeral. Phase 7 uses a Kubernetes port forward for browser access. AWS infrastructure, cloud identity, and durable production telemetry remain part of the [AWS migration](../migration-to-aws.md).

See the [Low-Level Design](lld.md) for HTTP contracts, transaction boundaries, state changes, and sequence diagrams. The C4 diagrams use the PlantUML standard library. The checked-in SVGs render in GitHub Markdown alongside links to the editable sources. [C4-PlantUML documentation](https://github.com/plantuml-stdlib/C4-PlantUML)
