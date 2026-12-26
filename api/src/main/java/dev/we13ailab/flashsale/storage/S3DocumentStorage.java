package dev.we13ailab.flashsale.storage;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

@Component
public class S3DocumentStorage {
    private final S3Client s3;
    private final S3Presigner presigner;
    private final MessagingProperties props;
    private final AwsResilience resilience;

    public S3DocumentStorage(S3Client s3, S3Presigner presigner, MessagingProperties props,
                             AwsResilience resilience) {
        this.s3 = s3;
        this.presigner = presigner;
        this.props = props;
        this.resilience = resilience;
    }

    public void put(String key, String content, String contentType) {
        String bucket = props.s3().invoicesBucket();
        boolean stored = resilience.execute("s3", "put s3 object", () -> {
            s3.putObject(PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(key)
                            .contentType(contentType)
                            .build(),
                    RequestBody.fromString(content));
            return true;
        }, () -> false);
        if (!stored) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Object storage unavailable");
        }
    }

    public List<S3ObjectView> list(int limit) {
        String bucket = props.s3().invoicesBucket();
        List<S3Object> objects = resilience.execute("s3", "list s3 objects", () -> {
            List<S3Object> found = new ArrayList<>();
            String token = null;
            do {
                ListObjectsV2Response response = s3.listObjectsV2(ListObjectsV2Request.builder()
                        .bucket(bucket)
                        .maxKeys(Math.max(1, Math.min(limit, 100)))
                        .continuationToken(token)
                        .build());
                found.addAll(response.contents());
                token = response.isTruncated() ? response.nextContinuationToken() : null;
            } while (token != null && found.size() < limit);
            return found;
        }, () -> null);
        if (objects == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Object storage unavailable");
        }
        return objects.stream()
                .map(object -> new S3ObjectView(
                        object.key(),
                        object.size() == null ? 0 : object.size(),
                        object.lastModified(),
                        presignedGetUrl(object.key())))
                .toList();
    }

    public String presignedGetUrl(String key) {
        try {
            PresignedGetObjectRequest presigned = presigner.presignGetObject(
                    GetObjectPresignRequest.builder()
                            .signatureDuration(props.s3().presignTtl())
                            .getObjectRequest(request -> request
                                    .bucket(props.s3().invoicesBucket())
                                    .key(key))
                            .build());
            return presigned.url().toString();
        } catch (RuntimeException error) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Object storage unavailable");
        }
    }

    public record S3ObjectView(String key, long sizeBytes, Instant lastModified, String presignedUrl) {}
}
