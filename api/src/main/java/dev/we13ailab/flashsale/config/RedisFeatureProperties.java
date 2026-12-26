package dev.we13ailab.flashsale.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.redis")
public record RedisFeatureProperties(boolean enabled, Duration productTtl, Duration reservationTtl,
                                     RateLimit rateLimit) {
    public record RateLimit(int maxRequests, Duration window) {
    }
}
