package dev.we13ailab.flashsale.ratelimit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.redis", name = "enabled", havingValue = "false")
public class NoOpOrderRateLimiter implements OrderRateLimiter {
    @Override
    public void check(String customerId) {
    }
}
