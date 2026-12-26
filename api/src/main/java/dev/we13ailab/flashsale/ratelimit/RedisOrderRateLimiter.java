package dev.we13ailab.flashsale.ratelimit;

import dev.we13ailab.flashsale.config.RedisFeatureProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.resilience.RedisResilience;
import dev.we13ailab.flashsale.util.RedisKeys;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.redis", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RedisOrderRateLimiter implements OrderRateLimiter {
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> script;
    private final RedisFeatureProperties properties;
    private final RedisResilience resilience;

    public RedisOrderRateLimiter(StringRedisTemplate redis, DefaultRedisScript<Long> script,
                                 RedisFeatureProperties properties, RedisResilience resilience) {
        this.redis = redis;
        this.script = script;
        this.properties = properties;
        this.resilience = resilience;
    }

    @Override
    public void check(String customerId) {
        long windowSeconds = Math.max(1, properties.rateLimit().window().toSeconds());
        Long count = resilience.execute("orderRateLimiter.check", () ->
                        redis.execute(script, List.of(RedisKeys.orderRateLimit(customerId)),
                                String.valueOf(windowSeconds)),
                () -> null);
        if (count == null) {
            return;
        }
        if (count > properties.rateLimit().maxRequests()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many order requests; retry after the rate-limit window");
        }
    }
}
