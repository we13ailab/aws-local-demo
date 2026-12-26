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
| JDBC URL | Docker MySQL or Floci RDS proxy | RDS endpoint and TLS |
| Redis host | Docker service | managed Redis endpoint |
| Redis settings | `local` defaults, optional env overrides | `REDIS_HOST`, `REDIS_PORT`, TTL and rate-limit env vars |
| Queue, topic, table, bucket names | local names | names scoped by account/environment |
| Credentials | dummy local keys | EKS workload identity |
| Secrets | local demo values in Floci | Secrets Manager |

`application.yaml` contains shared settings and requires `JDBC_URL`, `DB_USER`, and `DB_PASSWORD` from the environment in AWS profiles. `application-local.yaml`, `application-dev.yaml`, `application-qa.yaml`, and `application-prod.yaml` contain only non-secret differences. `local` provides demo database fallback values, enables Swagger/OpenAPI, and exposes Actuator `health,info,metrics,prometheus`; `dev`/`qa` enable Swagger/OpenAPI and expose `health,info`; `prod` disables Swagger/OpenAPI and exposes only `health`. Helm sets the active profile and resource identifiers. The AWS SDK should use its default credential chain in AWS and an endpoint override only for `local`.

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
