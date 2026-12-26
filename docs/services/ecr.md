# Amazon ECR

**Phase 7 — local image publishing implemented and deployed.** `scripts/deploy-floci-eks.sh` creates the `flashsale/api` repository when needed, builds the non-root API image, tags it with the current revision (adding `-dirty` when the worktree has uncommitted changes), and pushes it to Floci ECR. The Helm chart deploys that exact tag to the local EKS cluster. In real AWS, CI authenticates to the regional ECR registry and publishes immutable image digests.

**Isolated Floci check:**

```bash
aws --endpoint-url "$FLOCI_URL" ecr create-repository --repository-name flashsale/api
REPO_URI=$(aws --endpoint-url "$FLOCI_URL" ecr describe-repositories \
  --repository-names flashsale/api --query 'repositories[0].repositoryUri' --output text)
REGISTRY_HOST=${REPO_URI%%/*}
aws --endpoint-url "$FLOCI_URL" ecr get-login-password \
  | docker login --username AWS --password-stdin "$REGISTRY_HOST"
docker build -t "$REPO_URI:dev" -f api/Dockerfile .
docker push "$REPO_URI:dev"
aws --endpoint-url "$FLOCI_URL" ecr describe-images --repository-name flashsale/api
```

`api/Dockerfile` builds the runnable API image as UID 10001. The dashboard's ECR · EKS · Helm page shows the current repository, tag, digest, and push time. Floci uses a loopback `*.localhost` registry URI; EKS mirrors it over the shared Docker network. [Floci ECR](https://github.com/floci-io/floci/blob/main/docs/services/ecr.md)
