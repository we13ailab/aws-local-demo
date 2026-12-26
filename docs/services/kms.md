# AWS KMS

**Phase 5 — local integration implemented.** The local profile provisions the configured KMS key alias when missing. The local diagnostic probe performs an encrypt/decrypt round trip and writes, reads, then deletes a temporary SSE-KMS S3 probe object. It reports only the probe result and object key; it never uses customer data. Non-local profiles do not provision keys. Never put plaintext customer data in logs or the repository.

**Isolated Floci check:**

```bash
KEY_ID=$(aws --endpoint-url "$FLOCI_URL" kms create-key \
  --description flashsale-local --query KeyMetadata.KeyId --output text)
aws --endpoint-url "$FLOCI_URL" kms create-alias \
  --alias-name alias/flashsale-local --target-key-id "$KEY_ID"
aws --endpoint-url "$FLOCI_URL" kms describe-key --key-id alias/flashsale-local
```

`POST /dev/probes/kms` runs the integrated encrypt/decrypt and SSE-KMS S3 check. [Floci KMS](https://github.com/floci-io/floci/blob/main/docs/services/kms.md)
