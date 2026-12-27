# Profiles, namespaces, and configuration

Use four Spring profiles: `local`, `dev`, `qa`, and `prod`. `local` uses Floci endpoints and Docker services. The other three use real AWS endpoints discovered by the SDK and environment-specific resource names. Profiles select behavior and safe defaults; credentials come from the environment's workload identity and Secrets Manager.

| Profile | Kubernetes namespace | Data and integrations | Typical purpose |
| --- | --- | --- | --- |
| `local` | none for Compose; `dev` for Floci EKS | Floci services, Floci RDS, and Redis on the shared Docker network | developer laptop |
| `dev` | `dev` | development AWS resources | continuous integration and feature testing |
| `qa` | `qa` | QA AWS resources | acceptance and load tests |
| `prod` | `prod` | production AWS resources | customer traffic |

The local deployment script creates the `dev` namespace and installs one Helm release in Floci EKS, including the local observability stack. The chart includes QA and prod values for AWS clusters, with observability disabled by default. For actual AWS, prefer separate accounts and clusters for production isolation; still use the matching `dev`, `qa`, or `prod` namespace in each cluster. Namespace names alone are not a security boundary.

## Configuration contract

| Setting | Local | AWS |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `local` | `dev`, `qa`, or `prod` |
| Checkout policy | `COMMERCE_CHECKOUT_POLICY=flash-sale` by default | `standard` by default; set `flash-sale` to enable campaign limits |
| Flash-sale rules | `FLASH_SALE_MAX_QUANTITY_PER_ORDER`, optional `FLASH_SALE_STARTS_AT` and `FLASH_SALE_ENDS_AT` | same variables when a campaign policy is selected |
| `AWS_REGION` | `us-east-1` | deployment region |
| `AWS_ENDPOINT_URL` | `http://floci:4566` inside Compose | unset |
| `AWS_PUBLIC_ENDPOINT_URL` | `http://localhost:4566` in Compose/local | unset; uses real S3 endpoint |
| `AWS_ACCOUNT_ID` | `000000000000` | derived from the AWS account/STS |
| JDBC URL | Docker MySQL or Floci RDS proxy | RDS endpoint and TLS |
| Redis host | Docker service | managed Redis endpoint |
| Redis settings | `local` defaults, optional env overrides | `REDIS_HOST`, `REDIS_PORT`, TTL and rate-limit env vars |
| Queue, topic, table, bucket names | local names | names scoped by account/environment |
| Messaging settings | local defaults (`MESSAGING_PROVISION_RESOURCES=true`) | `MESSAGING_ENABLED`, queue/topic/table/bucket env vars; provision offline |
| Phase 5 platform services | local Floci provisioning; `RDS_MANAGED=true` in `local` by default; Compose API can use standalone MySQL | `PLATFORM_PROVISION_RESOURCES`, `RDS_MANAGED`, `DB_SECRET_ID`, `SIGNING_SECRET_ID`, SSM/KMS/IAM names |
| Phase 6 integrations | Floci EventBridge expiry, Cognito auth, CloudWatch Logs probe | `PHASE6_PROVISION_RESOURCES`, `RESERVATION_EXPIRY_ENABLED`, `COGNITO_ENABLED`, `COGNITO_USER_POOL_ID`, `COGNITO_APP_CLIENT_ID`, `CLOUDWATCH_LOG_GROUP`, `CLOUDWATCH_LOG_STREAM` |
| Phase 7 deployment | `scripts/deploy-floci-eks.sh`; Floci ECR image, real k3s EKS cluster, Helm API/worker release | AWS ECR/EKS, Kubernetes workload identity, externally managed secrets |
| AWS credentials | Compose services use local demo keys; the EKS deploy script creates or reuses a separate Floci IAM key in ignored `.local/floci-eks-credentials.json` for host-side `kubectl` authentication | EKS workload identity |
| Secrets | local demo values in Floci | Secrets Manager |

`application.yaml` contains shared settings and requires `JDBC_URL`, `DB_USER`, and `DB_PASSWORD` from the environment in AWS profiles. `application-local.yaml`, `application-dev.yaml`, `application-qa.yaml`, and `application-prod.yaml` contain only non-secret differences. `local` provides demo database fallback values, enables Swagger/OpenAPI, exposes Actuator `health,info,metrics,prometheus`, maps `/dev/**` diagnostics and `/dashboard`, defaults the AWS endpoint and demo credentials to Floci, enables startup resource provisioning, and schedules outbox/worker polling and reservation expiry. `dev`/`qa` use the AWS SDK default credential/endpoint chain, require Cognito pool and client identifiers when authentication is enabled, enable Swagger/OpenAPI, and expose only `health,info`; `prod` disables Swagger/OpenAPI and Prometheus metrics, exposes only `health`, and does not map `/dev/**` or `/dashboard`. Helm sets the active profile and resource identifiers. The AWS SDK should use its default credential chain in AWS and an endpoint override only for `local`.

Checkout uses the framework-free `commerce-core` module. The standard policy is the shared default. The local profile selects the flash-sale policy; the maximum quantity applies to one request, and optional campaign timestamps use an inclusive start and exclusive end. The order HTTP payload remains one product per order.

## Local EKS checks

```bash
bash scripts/deploy-floci-eks.sh
kubectl -n dev get deployments,pods,services
helm get values flashsale -n dev
curl -fsS http://localhost:18080/dev/dashboard/deployment | jq
```

H2 HTTP/error tests, Floci integration tests, and MySQL Testcontainers concurrency tests cover the current behavior. The Floci EKS `dev` release is deployed locally; AWS `dev`, `qa`, and `prod` have not been provisioned. See [project status](project-status.md) for the latest checks.
