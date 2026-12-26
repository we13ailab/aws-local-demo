# Helm and Kubernetes environments

**Phase 7.** One application chart deploys API, order worker, and notification worker. `values-dev.yaml`, `values-qa.yaml`, and `values-prod.yaml` set replicas, resources, external service names, and `SPRING_PROFILES_ACTIVE`. Use namespaces `dev`, `qa`, and `prod`, with one release per namespace. Secrets are supplied by the deployment identity and secret integration, never checked into values files.

**Planned deployment and checks:**

```bash
helm lint ./helm/flashsale
helm upgrade --install flashsale ./helm/flashsale -n dev --create-namespace -f helm/flashsale/values-dev.yaml
helm upgrade --install flashsale ./helm/flashsale -n qa --create-namespace -f helm/flashsale/values-qa.yaml
helm upgrade --install flashsale ./helm/flashsale -n prod --create-namespace -f helm/flashsale/values-prod.yaml
kubectl -n dev rollout status deployment/flashsale-api
kubectl -n qa get pods
kubectl -n prod get pods
helm test flashsale -n dev --logs
```

The chart and values files will be created in Phase 7. Helm deployments to real `prod` will be gated in CI, even though the local namespace is only a simulation. See [profiles and namespaces](../environments.md).
