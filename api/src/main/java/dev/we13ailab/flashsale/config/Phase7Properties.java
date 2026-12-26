package dev.we13ailab.flashsale.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.phase7")
public record Phase7Properties(boolean dashboardEnabled, String clusterName,
                               String namespace, String releaseName, String ecrRepository) {
}
