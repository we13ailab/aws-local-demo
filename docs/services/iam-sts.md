# IAM and STS

**Phase 5 — local integration implemented.** When local resource provisioning is enabled, the app creates or updates separate API, order worker, and notification worker roles with service-specific inline policies. `GET /dev/probes/identity` reports the active STS caller identity and role/policy names. Local dummy keys are never used in AWS. Production role trust and permission policies still need to be provisioned by deployment infrastructure using the chosen EKS workload identity mechanism.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" sts get-caller-identity
aws --endpoint-url "$FLOCI_URL" iam create-role --role-name flashsale-order-worker \
  --assume-role-policy-document '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"eks.amazonaws.com"},"Action":"sts:AssumeRole"}]}'
aws --endpoint-url "$FLOCI_URL" iam get-role --role-name flashsale-order-worker
```

The role above checks IAM CRUD only. Production workload trust and permissions will be defined in infrastructure code using the chosen EKS identity integration. [Floci IAM](https://github.com/floci-io/floci/blob/main/docs/services/iam.md)

The local Phase 7 deploy script provisions a separate Floci IAM access key for host-side EKS authentication because Floci rejects its public `test/test` credentials for `kubectl`. It is saved outside version control in `.local/floci-eks-credentials.json`; it is not used by deployed application pods or valid for AWS.
