# Amazon ECR

**Phase 7.** Build API and worker images, push them to Floci ECR, and deploy those exact image tags through Helm. In real AWS, CI authenticates to the regional ECR registry and publishes immutable image digests.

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

`api/Dockerfile` exists and builds the runnable API image as a non-root user. Phase 7 adds CI image publishing and EKS deployment. Floci's default registry URI uses a `*.localhost` hostname; some Docker setups require Floci's documented path URI option. [Floci ECR](https://github.com/floci-io/floci/blob/main/docs/services/ecr.md)
