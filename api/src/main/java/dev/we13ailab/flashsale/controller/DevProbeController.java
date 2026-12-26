package dev.we13ailab.flashsale.controller;

import dev.we13ailab.flashsale.exception.ApiException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Profile("local")
@RestController
@RequestMapping("/dev/probes")
public class DevProbeController {
    private final StringRedisTemplate redis;

    public DevProbeController(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @PostMapping("/redis")
    public RedisProbeResponse redis() {
        String key = "flashsale:probe:" + UUID.randomUUID();
        try {
            redis.opsForValue().set(key, "ok", java.time.Duration.ofSeconds(30));
            String value = redis.opsForValue().get(key);
            Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
            redis.delete(key);
            if (!"ok".equals(value) || ttl == null || ttl <= 0) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Redis probe failed");
            }
            return new RedisProbeResponse(true, ttl);
        } catch (ApiException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Redis unavailable");
        }
    }

    public record RedisProbeResponse(boolean ok, long ttlSeconds) {}
}
