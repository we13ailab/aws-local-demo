# Profiles, namespaces, and configuration

Use four Spring profiles: `local`, `dev`, `qa`, and `prod`. `local` uses Floci endpoints and Docker services. The other three use real AWS endpoints discovered by the SDK and environment-specific resource names. Profiles select behavior and safe defaults; credentials come from the environment's workload identity and Secrets Manager.

| Profile | Kubernetes namespace | Data and integrations | Typical purpose |
| --- | --- | --- | --- |
| `local` | none for Compose; `dev` for local EKS smoke tests | Floci and Docker | developer laptop |
| `dev` | `dev` | development AWS resources | continuous integration and feature testing |
| `qa` | `qa` | QA AWS resources | acceptance and load tests |
| `prod` | `prod` | production AWS resources | customer traffic |

The local EKS exercise will create all three namespaces and install three releases. For actual AWS, prefer separate accounts and clusters for production isolation; still use the matching `dev`, `qa`, or `prod` namespace in each cluster. Namespace names alone are not a security boundary.

## Configuration contract

| Setting | Local | AWS |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `local` | `dev`, `qa`, or `prod` |
| `AWS_REGION` | `us-east-1` | deployment region |
| `AWS_ENDPOINT_URL` | `http://floci:4566` inside Compose | unset |
| `AWS_PUBLIC_ENDPOINT_URL` | `http://localhost:4566` in Compose/local | unset; uses real S3 endpoint |
| `AWS_ACCOUNT_ID` | `000000000000` | derived from the AWS account/STS |
| JDBC URL | Docker MySQL or Floci RDS proxy | RDS endpoint and TLS |
| Redis host | Docker service | managed Redis endpoint |
| Redis settings | `local` defaults, optional env overrides | `REDIS_HOST`, `REDIS_PORT`, TTL and rate-limit env vars |
| Queue, topic, table, bucket names | local names | names scoped by account/environment |
| Messaging settings | local defaults (`MESSAGING_PROVISION_RESOURCES=true`) | `MESSAGING_ENABLED`, queue/topic/table/bucket env vars; provision offline |
| Phase 5 platform services | local Floci provisioning; managed RDS disabled by default | `PLATFORM_PROVISION_RESOURCES`, `RDS_MANAGED`, `DB_SECRET_ID`, `SIGNING_SECRET_ID`, SSM/KMS/IAM names |
| Phase 6 integrations | Floci EventBridge expiry, Cognito auth, CloudWatch Logs probe | `PHASE6_PROVISION_RESOURCES`, `RESERVATION_EXPIRY_ENABLED`, `COGNITO_ENABLED`, `COGNITO_USER_POOL_ID`, `COGNITO_APP_CLIENT_ID`, `CLOUDWATCH_LOG_GROUP`, `CLOUDWATCH_LOG_STREAM` |
| AWS credentials | dummy local keys in Compose | EKS workload identity |
| Secrets | local demo values in Floci | Secrets Manager |

`application.yaml` contains shared settings and requires `JDBC_URL`, `DB_USER`, and `DB_PASSWORD` from the environment in AWS profiles. `application-local.yaml`, `application-dev.yaml`, `application-qa.yaml`, and `application-prod.yaml` contain only non-secret differences. `local` provides demo database fallback values, enables Swagger/OpenAPI, exposes Actuator `health,info,metrics,prometheus`, maps `/dev/**` diagnostics and `/dashboard`, defaults the AWS endpoint and demo credentials to Floci, enables startup resource provisioning, and schedules outbox/worker polling and reservation expiry. `dev`/`qa` use the AWS SDK default credential/endpoint chain, require Cognito pool and client identifiers when authentication is enabled, enable Swagger/OpenAPI, and expose only `health,info`; `prod` disables Swagger/OpenAPI and Prometheus metrics, exposes only `health`, and does not map `/dev/**` or `/dashboard`. Helm sets the active profile and resource identifiers. The AWS SDK should use its default credential chain in AWS and an endpoint override only for `local`.

## Planned checks

```bash
kubectl -n dev get deployment flashsale-api -o jsonpath='{.spec.template.spec.containers[0].env}'
kubectl -n qa get deployment flashsale-api -o jsonpath='{.spec.template.spec.containers[0].env}'
kubectl -n prod get deployment flashsale-api -o jsonpath='{.spec.template.spec.containers[0].env}'
helm get values flashsale -n dev
helm get values flashsale -n qa
helm get values flashsale -n prod
```

The implementation tests will assert that the selected profile resolves the intended AWS region, resource names, and endpoint mode without printing secrets.
