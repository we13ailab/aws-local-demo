package dev.we13ailab.flashsale.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.messaging")
public record MessagingProperties(boolean enabled, boolean schedulingEnabled, boolean provisionResources,
                                  Outbox outbox, Sqs sqs, Sns sns, S3 s3, DynamoDb dynamodb, Ses ses) {
    public record Outbox(long pollIntervalMs, int batchSize, long initialBackoffMs, long maxBackoffMs) {
    }

    public record Sqs(String orderWorkQueue, String orderWorkDlq, long pollIntervalMs, int maxMessages,
                      long visibilityTimeoutMs, long retryDelayMs, int maxReceiveCount, long waitTimeMs) {
    }

    public record Sns(String orderEventsTopic, String timelineQueue, String timelineDlq,
                      String notificationQueue, String notificationDlq, long pollIntervalMs,
                      int maxMessages, long visibilityTimeoutMs, long retryDelayMs,
                      int maxReceiveCount, long waitTimeMs) {
    }

    public record S3(String invoicesBucket, Duration presignTtl) {
    }

    public record DynamoDb(String timelineTable) {
    }

    public record Ses(String fromAddress, String toAddress) {
    }
}
