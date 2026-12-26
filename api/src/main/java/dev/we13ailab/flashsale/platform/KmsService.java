package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.config.PlatformProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.CreateAliasRequest;
import software.amazon.awssdk.services.kms.model.CreateKeyRequest;
import software.amazon.awssdk.services.kms.model.DecryptRequest;
import software.amazon.awssdk.services.kms.model.DescribeKeyRequest;
import software.amazon.awssdk.services.kms.model.EncryptRequest;
import software.amazon.awssdk.services.kms.model.KmsException;
import software.amazon.awssdk.services.kms.model.KeyMetadata;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

@Service
public class KmsService {
    private final KmsClient kms;
    private final S3Client s3;
    private final PlatformProperties platform;
    private final MessagingProperties messaging;
    private final AwsResilience resilience;
    private final DemoActivityRecorder activity;

    public KmsService(KmsClient kms, S3Client s3, PlatformProperties platform,
                      MessagingProperties messaging, AwsResilience resilience,
                      DemoActivityRecorder activity) {
        this.kms = kms;
        this.s3 = s3;
        this.platform = platform;
        this.messaging = messaging;
        this.resilience = resilience;
        this.activity = activity;
    }

    public KeyInfo ensureKey() {
        String alias = platform.kms().keyAlias();
        return resilience.executeRequired("kms", "ensure key " + alias, () -> {
            KeyMetadata metadata = findKey(alias);
            if (metadata == null) {
                String keyId = kms.createKey(CreateKeyRequest.builder()
                        .description(platform.kms().keyDescription())
                        .build()).keyMetadata().keyId();
                kms.createAlias(CreateAliasRequest.builder()
                        .aliasName(alias)
                        .targetKeyId(keyId)
                        .build());
                metadata = findKey(alias);
            }
            if (metadata == null) {
                throw new IllegalStateException("KMS key alias is not available: " + alias);
            }
            logProvisioned(alias, metadata);
            return toInfo(alias, metadata);
        });
    }

    public KeyInfo describe() {
        String alias = platform.kms().keyAlias();
        KeyInfo info = resilience.execute("kms", "describe key " + alias,
                () -> {
                    KeyMetadata metadata = findKey(alias);
                    return metadata == null ? unavailable(alias) : toInfo(alias, metadata);
                }, () -> unavailable(alias));
        return info == null ? unavailable(alias) : info;
    }

    public KmsProbeResponse probeEncryptedObject() {
        KeyInfo key = describe();
        if (!key.available()) {
            if (platform.provisionResources()) {
                key = ensureKey();
            } else {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "KMS key unavailable");
            }
        }
        long start = System.nanoTime();
        String plaintext = "flashsale-kms-probe-" + UUID.randomUUID();
        String keyId = key.keyId();
        SdkBytes ciphertext = resilience.execute("kms", "encrypt probe", () ->
                kms.encrypt(EncryptRequest.builder()
                        .keyId(keyId)
                        .plaintext(SdkBytes.fromUtf8String(plaintext))
                        .build()).ciphertextBlob(), () -> null);
        if (ciphertext == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "KMS unavailable");
        }
        SdkBytes decrypted = resilience.execute("kms", "decrypt probe", () ->
                kms.decrypt(DecryptRequest.builder()
                        .keyId(keyId)
                        .ciphertextBlob(ciphertext)
                        .build()).plaintext(), () -> null);
        if (decrypted == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "KMS unavailable");
        }
        boolean encryptDecryptVerified = plaintext.equals(decrypted.asUtf8String());

        String bucket = messaging.s3().invoicesBucket();
        String objectKey = "probes/kms-" + UUID.randomUUID() + ".json";
        String objectBody = "{\"service\":\"kms\",\"probe\":true,\"keyAlias\":\""
                + key.keyAlias() + "\"}";
        boolean put = resilience.execute("s3", "put kms encrypted probe", () -> {
            s3.putObject(PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(objectKey)
                            .contentType("application/json")
                            .serverSideEncryption(ServerSideEncryption.AWS_KMS)
                            .ssekmsKeyId(keyId)
                            .build(),
                    software.amazon.awssdk.core.sync.RequestBody.fromString(objectBody));
            return true;
        }, () -> false);
        if (!put) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "S3 unavailable");
        }
        String downloaded;
        try {
            downloaded = resilience.execute("s3", "get kms encrypted probe", () -> {
                try (var response = s3.getObject(GetObjectRequest.builder()
                        .bucket(bucket).key(objectKey).build())) {
                    return new String(response.readAllBytes(), StandardCharsets.UTF_8);
                } catch (java.io.IOException error) {
                    throw new IllegalStateException("Unable to read KMS probe object", error);
                }
            }, () -> null);
        } finally {
            resilience.execute("s3", "delete kms encrypted probe", () -> {
                s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(objectKey).build());
                return true;
            }, () -> false);
        }
        if (downloaded == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "S3 unavailable");
        }
        boolean encryptedObjectVerified = objectBody.equals(downloaded);
        boolean ok = encryptDecryptVerified && encryptedObjectVerified;
        long durationMs = Math.max(0, (System.nanoTime() - start) / 1_000_000);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("keyAlias", key.keyAlias());
        details.put("keyId", keyId);
        details.put("bucket", bucket);
        details.put("objectKey", objectKey);
        details.put("encryptDecryptVerified", encryptDecryptVerified);
        details.put("encryptedObjectVerified", encryptedObjectVerified);
        if (ok) {
            activity.success("kms", "encrypt and store probe",
                    "KMS encrypt/decrypt and S3 SSE-KMS round trip succeeded", details);
        } else {
            activity.error("kms", "encrypt and store probe",
                    "KMS probe did not verify plaintext or encrypted object", details);
        }
        return new KmsProbeResponse(ok, key.keyAlias(), keyId, objectKey,
                encryptDecryptVerified, encryptedObjectVerified, durationMs);
    }

    private KeyMetadata findKey(String alias) {
        try {
            return kms.describeKey(DescribeKeyRequest.builder().keyId(alias).build()).keyMetadata();
        } catch (KmsException error) {
            String code = error.awsErrorDetails() == null ? null : error.awsErrorDetails().errorCode();
            if ("NotFoundException".equalsIgnoreCase(code) || "NotFound".equalsIgnoreCase(code)) {
                return null;
            }
            throw error;
        }
    }

    private void logProvisioned(String alias, KeyMetadata metadata) {
        org.slf4j.LoggerFactory.getLogger(KmsService.class).atDebug()
                .addKeyValue("keyAlias", alias)
                .addKeyValue("keyId", metadata.keyId())
                .log("KMS key alias resolved");
    }

    private KeyInfo toInfo(String alias, KeyMetadata metadata) {
        return new KeyInfo(true, alias, metadata.keyId(), metadata.arn(),
                Boolean.TRUE.equals(metadata.enabled()), metadata.description());
    }

    public KeyInfo unavailable(String alias) {
        return new KeyInfo(false, alias, null, null, false, null);
    }

    public record KeyInfo(boolean available, String keyAlias, String keyId, String arn,
                          boolean enabled, String description) {
    }

    public record KmsProbeResponse(boolean ok, String keyAlias, String keyId, String objectKey,
                                   boolean encryptDecryptVerified, boolean encryptedObjectVerified,
                                   long durationMs) {
    }
}
