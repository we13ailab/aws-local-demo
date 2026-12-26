# Amazon EKS

**Phase 7 — local EKS deployment implemented.** `scripts/deploy-floci-eks.sh` creates or reuses `flashsale-local` in Floci real EKS mode, which starts a k3s cluster. Helm deploys separate API and background worker workloads into the `dev` namespace, plus local Grafana observability. Alloy reads pod logs with namespace-scoped RBAC; Prometheus scrapes both workloads; the local app sends traces to Tempo. The dashboard reads the Floci EKS cluster state and namespaced Kubernetes deployment status using a read-only Role. QA and prod values files are included for cloud deployments; they are not deployed by the local script.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" eks create-cluster --name flashsale-local \
  --role-arn arn:aws:iam::000000000000:role/eks-role \
  --resources-vpc-config 'subnetIds=[],securityGroupIds=[]'
aws --endpoint-url "$FLOCI_URL" eks wait cluster-active --name flashsale-local
aws --endpoint-url "$FLOCI_URL" eks update-kubeconfig --name flashsale-local
kubectl get nodes
kubectl create namespace dev
kubectl create namespace qa
kubectl create namespace prod
kubectl get namespaces
```

For the complete local workflow, run `bash scripts/deploy-floci-eks.sh`; it also builds and pushes the image, creates local secrets, installs the Helm chart, waits for API, worker, and observability rollouts, and leaves forwards at `http://localhost:18080/dashboard` and `http://localhost:3000`. The script creates a dedicated Floci IAM access key because EKS rejects the public `test/test` key, and stores it with owner-only permissions in ignored `.local/floci-eks-credentials.json`. `kubectl -n dev get deployments,pods` shows the rollout. AWS still needs real VPC subnets, security groups, access entries, and workload identity. [Floci EKS](https://github.com/floci-io/floci/blob/main/docs/services/eks.md)
