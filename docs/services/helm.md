# Helm and Kubernetes environments

**Phase 7 — local chart deployed.** `helm/flashsale` deploys a non-root API pod and a separate worker pod from the same ECR image. The API serves the interactive dashboard; only the worker has polling enabled. The dashboard includes controls for implemented services and a deployment page that reads ECR image metadata, EKS cluster state, and Kubernetes rollout readiness. The current Floci EKS release is in `dev`; `values-qa.yaml` and `values-prod.yaml` are for AWS clusters and use AWS credentials plus an externally created `flashsale-runtime` Secret. No secret values are stored in Helm values.

**Local deployment and checks:**

```bash
helm lint ./helm/flashsale -f helm/flashsale/values-dev.yaml
bash scripts/deploy-floci-eks.sh
helm list -n dev
kubectl -n dev get deployments,pods,services
curl -fsS http://localhost:18080/dev/dashboard/deployment | jq
```

For a prepared AWS cluster, provide `flashsale-runtime` as a Kubernetes Secret before installing the QA or prod values:

```bash
helm upgrade --install flashsale ./helm/flashsale -n qa --create-namespace -f helm/flashsale/values-qa.yaml
helm upgrade --install flashsale ./helm/flashsale -n prod --create-namespace -f helm/flashsale/values-prod.yaml
kubectl -n dev rollout status deployment/flashsale-api
kubectl -n dev rollout status deployment/flashsale-worker
```

Promotion to real `prod` remains a gated release step. See [profiles and namespaces](../environments.md).
