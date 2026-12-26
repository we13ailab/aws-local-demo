package dev.we13ailab.flashsale.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.platform")
public record PlatformProperties(boolean provisionResources, boolean loadSecretsOnStartup,
                                 Rds rds, Secrets secrets, Ssm ssm, Kms kms, Iam iam) {
    public record Rds(boolean managed, String instanceIdentifier, String instanceClass, String engine,
                      String databaseName, int allocatedStorageGb, String masterUsername,
                      String masterUserPassword, int startupTimeoutSeconds) {
    }

    public record Secrets(String dbSecretId, String signingSecretId) {
    }

    public record Ssm(String maxOrderQuantityParameter, String notificationSubjectTemplateParameter,
                      Duration cacheTtl) {
    }

    public record Kms(String keyAlias, String keyDescription) {
    }

    public record Iam(String apiRoleName, String orderWorkerRoleName, String notificationRoleName) {
    }
}
