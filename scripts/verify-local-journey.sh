#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."
for command in docker curl jq; do
    command -v "$command" >/dev/null || { echo "$command is required" >&2; exit 1; }
done

work_dir=$(mktemp -d)
project="flashsale-e2e-$(printf '%s' "${work_dir##*.}" | tr '[:upper:]' '[:lower:]')"
compose=(docker compose --project-name "$project" -f compose.yaml -f "$work_dir/compose.yaml")

cleanup() {
    local result=$?
    trap - EXIT
    if (( result != 0 )); then
        "${compose[@]}" ps -a >&2 || true
        "${compose[@]}" logs --tail 60 >&2 || true
    fi
    if ! "${compose[@]}" down --volumes --remove-orphans --rmi local; then
        echo "Cleanup failed for Compose project $project" >&2
        if (( result == 0 )); then result=1; fi
    fi
    rm -f -- "$work_dir/compose.yaml" "$work_dir/response.json"
    rmdir -- "$work_dir"
    exit "$result"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# Use the project's MySQL service for this run. Without the socket mount,
# the isolated emulator cannot create Docker resources outside the project.
cat > "$work_dir/compose.yaml" <<'YAML'
services:
  mysql:
    ports: !reset []
  redis:
    ports: !reset []
  floci:
    ports: !override
      - "127.0.0.1::4566"
    volumes: !reset []
    environment:
      FLOCI_STORAGE_MODE: memory
  api:
    ports: !override
      - "127.0.0.1::8080"
    environment:
      RDS_MANAGED: "false"
      COGNITO_ENABLED: "true"
      MANAGEMENT_TRACING_EXPORT_ENABLED: "false"
      AWS_PUBLIC_ENDPOINT_URL: ${JOURNEY_FLOCI_URL:-http://127.0.0.1:4566}
YAML

wait_for() {
    local label=$1 deadline=$((SECONDS + $2))
    shift 2
    until "$@"; do
        if (( SECONDS >= deadline )); then
            echo "Timed out waiting for $label" >&2
            return 1
        fi
        sleep 1
    done
}

request() {
    local expected=$1 method=$2 path=$3 status
    shift 3
    status=$(curl -sS --max-time 30 -X "$method" -o "$work_dir/response.json" \
        -w '%{http_code}' "$api_url$path" "$@")
    if [[ "$status" != "$expected" ]]; then
        echo "$method $path returned HTTP $status, expected $expected" >&2
        return 1
    fi
    cat "$work_dir/response.json"
}

json_header=(-H 'Content-Type: application/json')

sign_in() {
    local username=$1 password='Local-Journey-Password-123!' signup credentials token user_sub
    credentials=$(jq -cn --arg username "$username" --arg password "$password" \
        '{username:$username,password:$password}')
    signup=$(request 201 POST /dev/dashboard/cognito/users "${json_header[@]}" \
        -d "$(jq -c '. + {email:(.username + "@example.test")}' <<<"$credentials")")
    user_sub=$(jq -er '.userSub' <<<"$signup")
    request 200 POST /dev/dashboard/cognito/users/confirm "${json_header[@]}" \
        -d "$(jq -c 'del(.password)' <<<"$credentials")" >/dev/null
    token=$(request 200 POST /dev/dashboard/cognito/token "${json_header[@]}" -d "$credentials" \
        | jq -er '.value')
    jq -cn --arg sub "$user_sub" --arg token "$token" '{sub:$sub,token:$token}'
}

api_ready() {
    curl -fsS --max-time 4 "$api_url/actuator/health" 2>/dev/null | jq -e '.status == "UP"' >/dev/null
}

floci_ready() {
    curl -fsS --max-time 4 -o /dev/null "$JOURNEY_FLOCI_URL/_floci/health" 2>/dev/null
}

order_confirmed() {
    curl -fsS --max-time 4 "${owner_auth[@]}" "$api_url/api/orders/$order_id" \
        | jq -e '.status == "CONFIRMED"' >/dev/null
}

timeline_ready() {
    curl -fsS --max-time 4 "${owner_auth[@]}" "$api_url/api/orders/$order_id/timeline" \
        | jq -e --arg id "$order_id" \
            '[.[] | select(.orderId == $id) | .status] | contains(["PLACED", "CONFIRMED"])' >/dev/null
}

email_ready() {
    curl -fsS --max-time 4 "$api_url/dev/dashboard/ses" \
        | jq -e --arg id "$order_id" \
            'any(.capturedEmails[]; ((.textBody // "") | contains($id) and contains("CONFIRMED")))' >/dev/null
}

echo "Starting isolated Compose project $project"
"${compose[@]}" up -d floci
export JOURNEY_FLOCI_URL
JOURNEY_FLOCI_URL="http://$("${compose[@]}" port floci 4566)"
wait_for Floci 90 floci_ready
"${compose[@]}" up --build -d api
api_url="http://$("${compose[@]}" port api 8080)"
wait_for 'API readiness' 300 api_ready

owner=$(sign_in checkout-owner)
other=$(sign_in checkout-other)
customer_id=$(jq -er '.sub' <<<"$owner")
owner_auth=(-H "Authorization: Bearer $(jq -er '.token' <<<"$owner")")
other_auth=(-H "Authorization: Bearer $(jq -er '.token' <<<"$other")")

product=$(request 201 POST /api/products "${json_header[@]}" \
    -d '{"sku":"journey-mug","name":"Journey travel mug","priceCents":2499}')
product_id=$(jq -er '.id' <<<"$product")
request 200 POST "/api/inventory/$product_id/adjustments" "${json_header[@]}" -d '{"delta":3}' \
    | jq -e '.availableQuantity == 3' >/dev/null

order_body=$(jq -cn --arg customerId "$customer_id" --argjson productId "$product_id" \
    '{customerId:$customerId,productId:$productId,quantity:2}')
order_headers=("${owner_auth[@]}" "${json_header[@]}" -H 'Idempotency-Key: journey-order')
order=$(request 201 POST /api/orders "${order_headers[@]}" -d "$order_body")
order_id=$(jq -er '.id' <<<"$order")
request 200 POST /api/orders "${order_headers[@]}" -d "$order_body" \
    | jq -e --arg id "$order_id" '.id == $id' >/dev/null
request 200 GET "/api/products/$product_id" | jq -e '.availableQuantity == 1' >/dev/null
request 409 POST /api/orders "${owner_auth[@]}" "${json_header[@]}" \
    -H 'Idempotency-Key: oversell-order' -d "$order_body" | jq -e '.status == 409' >/dev/null

echo 'Checking scheduled fulfillment, timeline, and SES'
wait_for 'order confirmation' 90 order_confirmed
wait_for 'DynamoDB timeline' 90 timeline_ready
wait_for 'captured confirmation email' 90 email_ready

echo 'Checking invoice creation, ownership, and S3 download'
order_path="/api/orders/$order_id"
request 201 POST "$order_path/invoice" "${owner_auth[@]}" \
    | jq -e --arg id "$order_id" '.orderId == $id and .objectKey == ("invoices/" + $id + ".json")' >/dev/null
request 403 GET "$order_path/timeline" "${other_auth[@]}" | jq -e '.status == 403' >/dev/null
request 403 POST "$order_path/invoice" "${other_auth[@]}" | jq -e '.status == 403' >/dev/null
request 403 GET "$order_path/invoice-url" "${other_auth[@]}" | jq -e '.status == 403' >/dev/null
invoice_url=$(request 200 GET "$order_path/invoice-url" "${owner_auth[@]}" \
    | jq -er --arg endpoint "$JOURNEY_FLOCI_URL/" '.presignedUrl | select(startswith($endpoint))')
curl -fsS --max-time 15 "$invoice_url" | jq -e --arg id "$order_id" --arg customer "$customer_id" \
    '.orderId == $id and .customerId == $customer and .quantity == 2 and .totalCents == 4998 and .status == "CONFIRMED"' >/dev/null

request 200 POST "$order_path/cancel" "${owner_auth[@]}" | jq -e '.status == "CANCELLED"' >/dev/null
request 200 GET "/api/products/$product_id" | jq -e '.availableQuantity == 3' >/dev/null
echo 'Phase 8 local journey passed'
