package dev.we13ailab.flashsale.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.phase6")
public record Phase6Properties(boolean provisionResources, Expiry expiry,
                               Cognito cognito, CloudWatch cloudWatch) {
    public record Expiry(boolean enabled, String queue, String deadLetterQueue, String ruleName,
                         String scheduleExpression, Duration reservationTtl, int batchSize,
                         long visibilityTimeoutMs, long retryDelayMs) {
    }

    public record Cognito(boolean enabled, String userPoolId, String userPoolName,
                          String appClientId, String appClientName) {
    }

    public record CloudWatch(String logGroup, String logStream) {
    }
}
