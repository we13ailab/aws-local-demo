package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.we13ailab.flashsale.resilience.RedisResilience;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RedisResilienceTest {
    @Test
    void opensCircuitAfterRepeatedFailuresAndUsesFallback() {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(2)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .build());
        RedisResilience resilience = new RedisResilience(registry);
        AtomicInteger calls = new AtomicInteger();

        for (int attempt = 0; attempt < 5; attempt++) {
            String result = resilience.execute("test.operation", () -> {
                calls.incrementAndGet();
                throw new IllegalStateException("Redis unavailable");
            }, () -> "fallback");
            assertEquals("fallback", result);
        }
        assertEquals(2, calls.get());
    }
}
