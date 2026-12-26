#!/usr/bin/env bash
set -euo pipefail

API_URL=${API_URL:-http://localhost:8080}
command -v jq >/dev/null || { echo 'jq is required' >&2; exit 1; }

curl -fsS "$API_URL/actuator/health" | jq -e '.status == "UP"' >/dev/null
curl -fsS "$API_URL/v3/api-docs" | jq -e '.paths["/api/orders"] != null' >/dev/null

sku="demo-$(date +%s)-$$"
product=$(curl -fsS -X POST "$API_URL/api/products" \
  -H 'Content-Type: application/json' \
  -d "{\"sku\":\"$sku\",\"name\":\"Demo product\",\"priceCents\":1299}")
product_id=$(jq -r '.id' <<<"$product")
curl -fsS -X POST "$API_URL/api/inventory/$product_id/adjustments" \
  -H 'Content-Type: application/json' -d '{"delta":3}' \
  | jq -e '.availableQuantity == 3' >/dev/null

key="smoke-$sku"
payload="{\"customerId\":\"smoke-customer\",\"productId\":$product_id,\"quantity\":2}"
order=$(curl -fsS -X POST "$API_URL/api/orders" \
  -H 'Content-Type: application/json' -H "Idempotency-Key: $key" -d "$payload")
order_id=$(jq -r '.id' <<<"$order")
repeat=$(curl -fsS -X POST "$API_URL/api/orders" \
  -H 'Content-Type: application/json' -H "Idempotency-Key: $key" -d "$payload")
test "$(jq -r '.id' <<<"$repeat")" = "$order_id"
curl -fsS "$API_URL/api/products/$product_id" | jq -e '.availableQuantity == 1' >/dev/null
status=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$API_URL/api/orders" \
  -H 'Content-Type: application/json' -H "Idempotency-Key: oversell-$sku" \
  -d "{\"customerId\":\"smoke-customer\",\"productId\":$product_id,\"quantity\":2}")
test "$status" = 409
curl -fsS -X POST "$API_URL/api/orders/$order_id/cancel" | jq -e '.status == "CANCELLED"' >/dev/null
curl -fsS "$API_URL/api/products/$product_id" | jq -e '.availableQuantity == 3' >/dev/null

echo "Smoke test passed: product=$product_id order=$order_id"
