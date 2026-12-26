# Amazon EKS

**Phase 7.** Use Floci's real EKS mode, which starts a k3s cluster. Deploy API and workers as separate workloads, then create `dev`, `qa`, and `prod` namespaces. Each namespace gets its own Helm release and profile settings. For local resource limits, run one environment at a time if necessary while preserving all three namespace definitions.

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

The role and networking inputs will be provisioned by a script; they are shown here to expose the EKS call. The actual AWS cluster will use real VPC subnets, security groups, access entries, and workload identity. [Floci EKS](https://github.com/floci-io/floci/blob/main/docs/services/eks.md)
