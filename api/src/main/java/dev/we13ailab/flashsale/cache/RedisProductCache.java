package dev.we13ailab.flashsale.cache;

import dev.we13ailab.flashsale.config.RedisFeatureProperties;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.resilience.RedisResilience;
import dev.we13ailab.flashsale.util.RedisKeys;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(prefix = "app.redis", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RedisProductCache implements ProductCache {
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final RedisFeatureProperties properties;
    private final RedisResilience resilience;
    private final Counter hits;
    private final Counter misses;
    private final Counter errors;

    public RedisProductCache(StringRedisTemplate redis, ObjectMapper json,
                             RedisFeatureProperties properties, RedisResilience resilience,
                             MeterRegistry meters) {
        this.redis = redis;
        this.json = json;
        this.properties = properties;
        this.resilience = resilience;
        this.hits = counter(meters, "hit");
        this.misses = counter(meters, "miss");
        this.errors = counter(meters, "error");
    }

    @Override
    public Optional<Product> get(long productId) {
        return resilience.execute("productCache.get", () -> {
            String value = redis.opsForValue().get(RedisKeys.product(productId));
            if (value == null) {
                misses.increment();
                return Optional.empty();
            }
            hits.increment();
            return Optional.of(json.readValue(value, Product.class));
        }, () -> {
            errors.increment();
            return Optional.empty();
        });
    }

    @Override
    public void put(Product product) {
        resilience.run("productCache.put", () -> {
            try {
                redis.opsForValue().set(RedisKeys.product(product.id()),
                        json.writeValueAsString(product), properties.productTtl());
            } catch (Exception error) {
                throw new IllegalStateException("Unable to serialize product cache entry", error);
            }
        }, errors::increment);
    }

    @Override
    public void evict(long productId) {
        resilience.run("productCache.evict", () -> redis.delete(RedisKeys.product(productId)),
                errors::increment);
    }

    private static Counter counter(MeterRegistry meters, String result) {
        return Counter.builder("flashsale.cache")
                .tag("cache", "product")
                .tag("result", result)
                .register(meters);
    }
}
