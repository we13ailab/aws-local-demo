package dev.we13ailab.flashsale.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.script.DefaultRedisScript;

@Configuration
@EnableConfigurationProperties(RedisFeatureProperties.class)
public class RedisConfiguration {
    private static final String RATE_LIMIT_SCRIPT = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
              redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """;

    @Bean
    public DefaultRedisScript<Long> orderRateLimitScript() {
        return new DefaultRedisScript<>(RATE_LIMIT_SCRIPT, Long.class);
    }
}
