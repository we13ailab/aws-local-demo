package dev.we13ailab.flashsale.cache;

import dev.we13ailab.flashsale.config.RedisFeatureProperties;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.resilience.RedisResilience;
import dev.we13ailab.flashsale.util.RedisKeys;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.redis", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RedisReservationLease implements ReservationLease {
    private final StringRedisTemplate redis;
    private final RedisFeatureProperties properties;
    private final RedisResilience resilience;

    public RedisReservationLease(StringRedisTemplate redis, RedisFeatureProperties properties,
                                 RedisResilience resilience) {
        this.redis = redis;
        this.properties = properties;
        this.resilience = resilience;
    }

    @Override
    public void open(Order order) {
        resilience.run("reservationLease.open", () ->
                redis.opsForValue().set(RedisKeys.reservation(order.id()),
                        order.status().name(), properties.reservationTtl()), () -> {
        });
    }

    @Override
    public void close(String orderId) {
        resilience.run("reservationLease.close", () -> redis.delete(RedisKeys.reservation(orderId)),
                () -> {
                });
    }
}
