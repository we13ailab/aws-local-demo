package dev.we13ailab.flashsale.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.aws")
public record AwsProperties(String region, String endpoint, String publicEndpoint,
                            String accessKey, String secretKey, String accountId) {
    public boolean hasEndpointOverride() {
        return endpoint != null && !endpoint.isBlank();
    }
}
