#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT_DIR"

FLOCI_URL=${FLOCI_URL:-http://localhost:4566}
AWS_REGION=${AWS_REGION:-us-east-1}
CLUSTER_NAME=${EKS_CLUSTER_NAME:-flashsale-local}
NAMESPACE=${K8S_NAMESPACE:-dev}
RELEASE_NAME=${HELM_RELEASE_NAME:-flashsale}
ECR_REPOSITORY=${ECR_REPOSITORY:-flashsale/api}
DASHBOARD_PORT=${DASHBOARD_PORT:-18080}

if [ -z "${IMAGE_TAG:-}" ]; then
    IMAGE_TAG="phase7-$(git rev-parse --short HEAD)"
    if ! git diff --quiet || ! git diff --cached --quiet || [ -n "$(git ls-files --others --exclude-standard)" ]; then
        IMAGE_TAG="${IMAGE_TAG}-dirty"
    fi
fi

for binary in docker aws kubectl helm curl jq openssl; do
    command -v "$binary" >/dev/null || { echo "$binary is required" >&2; exit 1; }
done

export AWS_REGION AWS_DEFAULT_REGION="$AWS_REGION"
export AWS_ACCESS_KEY_ID=${AWS_ACCESS_KEY_ID:-test}
export AWS_SECRET_ACCESS_KEY=${AWS_SECRET_ACCESS_KEY:-test}
export AWS_ENDPOINT_URL="$FLOCI_URL"
export AWS_ENDPOINT_URL_EKS="$FLOCI_URL"
export AWS_ENDPOINT_URL_ECR="$FLOCI_URL"
export AWS_PAGER=""

# Floci intentionally refuses the public test/test key for EKS authentication.
# Keep one generated local deployer key in an ignored, owner-only file so the
# AWS CLI exec credential used by kubectl can authenticate on later runs.
if [ "$AWS_ACCESS_KEY_ID" = test ] && [ "$AWS_SECRET_ACCESS_KEY" = test ]; then
    CREDENTIAL_FILE="$ROOT_DIR/.local/floci-eks-credentials.json"
    mkdir -p "$(dirname "$CREDENTIAL_FILE")"
    if [ -s "$CREDENTIAL_FILE" ]; then
        chmod 600 "$CREDENTIAL_FILE"
    else
        aws --endpoint-url "$FLOCI_URL" iam create-user \
            --user-name flashsale-local-deployer >/dev/null 2>&1 || true
        (umask 077; aws --endpoint-url "$FLOCI_URL" iam create-access-key \
            --user-name flashsale-local-deployer --output json > "$CREDENTIAL_FILE")
    fi
    export AWS_ACCESS_KEY_ID=$(jq -er '.AccessKey.AccessKeyId' "$CREDENTIAL_FILE")
    export AWS_SECRET_ACCESS_KEY=$(jq -er '.AccessKey.SecretAccessKey' "$CREDENTIAL_FILE")
fi

echo "Starting Floci and Redis on the Compose network…"
docker compose up -d floci redis
for attempt in $(seq 1 60); do
    if curl -fsS "$FLOCI_URL/_floci/health" >/dev/null; then break; fi
    if [ "$attempt" -eq 60 ]; then echo "Floci did not become healthy" >&2; exit 1; fi
    sleep 2
done
aws --endpoint-url "$FLOCI_URL" sts get-caller-identity >/dev/null

echo "Preparing Floci ECR image $ECR_REPOSITORY:$IMAGE_TAG…"
aws --endpoint-url "$FLOCI_URL" ecr describe-repositories \
    --repository-names "$ECR_REPOSITORY" >/dev/null 2>&1 \
    || aws --endpoint-url "$FLOCI_URL" ecr create-repository \
        --repository-name "$ECR_REPOSITORY" >/dev/null
REPOSITORY_URI=$(aws --endpoint-url "$FLOCI_URL" ecr describe-repositories \
    --repository-names "$ECR_REPOSITORY" --query 'repositories[0].repositoryUri' --output text)
REGISTRY_HOST=${REPOSITORY_URI%%/*}
aws --endpoint-url "$FLOCI_URL" ecr get-login-password \
    | docker login --username AWS --password-stdin "$REGISTRY_HOST"
docker build -t "$REPOSITORY_URI:$IMAGE_TAG" -f api/Dockerfile .
docker push "$REPOSITORY_URI:$IMAGE_TAG"

echo "Preparing Floci EKS cluster $CLUSTER_NAME…"
if ! aws --endpoint-url "$FLOCI_URL" eks describe-cluster --name "$CLUSTER_NAME" >/dev/null 2>&1; then
    aws --endpoint-url "$FLOCI_URL" eks create-cluster \
        --name "$CLUSTER_NAME" \
        --role-arn "arn:aws:iam::000000000000:role/flashsale-local-eks" \
        --resources-vpc-config 'subnetIds=[],securityGroupIds=[]' >/dev/null
fi
cluster_status=
for attempt in $(seq 1 120); do
    cluster_status=$(aws --endpoint-url "$FLOCI_URL" eks describe-cluster \
        --name "$CLUSTER_NAME" --query 'cluster.status' --output text 2>/dev/null || true)
    if [ "$cluster_status" = ACTIVE ]; then break; fi
    if [ "$attempt" -eq 120 ]; then echo "EKS cluster status is $cluster_status" >&2; exit 1; fi
    sleep 2
done

KUBECONFIG_PATH=${KUBECONFIG:-$HOME/.kube/config}
export KUBECONFIG="$KUBECONFIG_PATH"
aws --endpoint-url "$FLOCI_URL" eks update-kubeconfig \
    --name "$CLUSTER_NAME" --region "$AWS_REGION" --kubeconfig "$KUBECONFIG_PATH"
kubectl get nodes --request-timeout=60s
kubectl create namespace "$NAMESPACE" --dry-run=client -o yaml | kubectl apply -f -

# Local-only credentials are kept in a namespaced Kubernetes Secret, not in chart values.
kubectl -n "$NAMESPACE" create secret generic flashsale-runtime \
    --from-literal=JDBC_URL=jdbc:mysql://mysql:3306/flashsale \
    --from-literal=DB_USER=app \
    --from-literal=DB_PASSWORD=local-only-password \
    --from-literal=RDS_MASTER_USERNAME=root \
    --from-literal=RDS_MASTER_USER_PASSWORD=local-only-password \
    --dry-run=client -o yaml | kubectl apply -f -

GRAFANA_PASSWORD_FILE="$ROOT_DIR/.local/grafana-admin-password"
mkdir -p "$(dirname "$GRAFANA_PASSWORD_FILE")"
if [ ! -s "$GRAFANA_PASSWORD_FILE" ]; then
    (umask 077; openssl rand -hex 24 > "$GRAFANA_PASSWORD_FILE")
fi
chmod 600 "$GRAFANA_PASSWORD_FILE"
kubectl -n "$NAMESPACE" create secret generic flashsale-grafana-admin \
    --from-file=admin-password="$GRAFANA_PASSWORD_FILE" \
    --dry-run=client -o yaml | kubectl apply -f -

helm lint helm/flashsale -f helm/flashsale/values-dev.yaml
helm upgrade --install "$RELEASE_NAME" helm/flashsale \
    --namespace "$NAMESPACE" \
    --values helm/flashsale/values-dev.yaml \
    --set-string deploymentDashboard.clusterName="$CLUSTER_NAME" \
    --set-string deploymentDashboard.ecrRepository="$ECR_REPOSITORY" \
    --set-string image.repository="$REPOSITORY_URI" \
    --set-string image.tag="$IMAGE_TAG" \
    --timeout 15m

kubectl -n "$NAMESPACE" rollout status deployment/flashsale-api --timeout=15m
kubectl -n "$NAMESPACE" rollout status deployment/flashsale-worker --timeout=15m
kubectl -n "$NAMESPACE" rollout status deployment/flashsale-observability --timeout=10m
kubectl -n "$NAMESPACE" rollout status deployment/flashsale-log-collector --timeout=5m
kubectl -n "$NAMESPACE" get deployments,pods,services

mkdir -p logs
PORT_FORWARD_PID_FILE="$ROOT_DIR/logs/floci-eks-port-forward.pid"
if [ -f "$PORT_FORWARD_PID_FILE" ] && kill -0 "$(cat "$PORT_FORWARD_PID_FILE")" 2>/dev/null; then
    kill "$(cat "$PORT_FORWARD_PID_FILE")" 2>/dev/null || true
fi
nohup kubectl -n "$NAMESPACE" port-forward "service/flashsale-api" "$DASHBOARD_PORT:8080" \
    >"$ROOT_DIR/logs/floci-eks-port-forward.log" 2>&1 </dev/null &
echo $! > "$PORT_FORWARD_PID_FILE"

GRAFANA_PORT=${GRAFANA_PORT:-3000}
GRAFANA_PORT_FORWARD_PID_FILE="$ROOT_DIR/logs/grafana-port-forward.pid"
if [ -f "$GRAFANA_PORT_FORWARD_PID_FILE" ] && kill -0 "$(cat "$GRAFANA_PORT_FORWARD_PID_FILE")" 2>/dev/null; then
    kill "$(cat "$GRAFANA_PORT_FORWARD_PID_FILE")" 2>/dev/null || true
fi
nohup kubectl -n "$NAMESPACE" port-forward service/flashsale-observability "$GRAFANA_PORT:3000" \
    >"$ROOT_DIR/logs/grafana-port-forward.log" 2>&1 </dev/null &
echo $! > "$GRAFANA_PORT_FORWARD_PID_FILE"

API_URL="http://localhost:$DASHBOARD_PORT"
for attempt in $(seq 1 60); do
    if curl -fsS "$API_URL/actuator/health" >/dev/null; then break; fi
    if [ "$attempt" -eq 60 ]; then echo "API port-forward did not become ready" >&2; exit 1; fi
    sleep 1
done
curl -fsS "$API_URL/actuator/health" | jq -e '.status == "UP"' >/dev/null
curl -fsS "$API_URL/dashboard" >/dev/null
curl -fsS "$API_URL/dev/dashboard/deployment" \
    | jq -e --arg cluster "$CLUSTER_NAME" '.clusterName == $cluster and .enabled == true' >/dev/null
GRAFANA_URL="http://localhost:$GRAFANA_PORT"
for attempt in $(seq 1 60); do
    if curl -fsS "$GRAFANA_URL/api/health" >/dev/null; then break; fi
    if [ "$attempt" -eq 60 ]; then echo "Grafana port-forward did not become ready" >&2; exit 1; fi
    sleep 1
done
curl -fsS "$GRAFANA_URL/api/health" | jq -e '.database == "ok"' >/dev/null

echo "Local EKS deployment is ready."
echo "Dashboard: $API_URL/dashboard"
echo "Grafana:   $GRAFANA_URL (anonymous read-only; admin password in .local/grafana-admin-password)"
echo "Swagger:   $API_URL/swagger-ui.html"
echo "Image:     $REPOSITORY_URI:$IMAGE_TAG"
echo "Deployment: kubectl -n $NAMESPACE get deployments,pods"
echo "Stop dashboard forwarding: kill $(cat "$PORT_FORWARD_PID_FILE")"
echo "Stop Grafana forwarding:   kill $(cat "$GRAFANA_PORT_FORWARD_PID_FILE")"
