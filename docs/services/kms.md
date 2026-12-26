# AWS KMS

**Phase 5.** Define keys and policies for data protection where customer-managed keys are needed. Prefer service-managed encryption until a requirement calls for distinct key ownership. Never put plaintext customer data in logs or the repository.

**Isolated Floci check:**

```bash
KEY_ID=$(aws --endpoint-url "$FLOCI_URL" kms create-key \
  --description flashsale-local --query KeyMetadata.KeyId --output text)
aws --endpoint-url "$FLOCI_URL" kms create-alias \
  --alias-name alias/flashsale-local --target-key-id "$KEY_ID"
aws --endpoint-url "$FLOCI_URL" kms describe-key --key-id alias/flashsale-local
```

**Planned integrated check:** write and read an encrypted S3 object and verify the deployed role has only the necessary KMS actions. [Floci KMS](https://github.com/floci-io/floci/blob/main/docs/services/kms.md)
