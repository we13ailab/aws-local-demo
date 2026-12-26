package dev.we13ailab.flashsale.resilience;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class RedisResilience {
    private static final Logger log = LoggerFactory.getLogger(RedisResilience.class);
    private final CircuitBreaker circuitBreaker;

    public RedisResilience(CircuitBreakerRegistry registry) {
        this.circuitBreaker = registry.circuitBreaker("redis");
    }

    public <T> T execute(String operation, Supplier<T> action, Supplier<T> fallback) {
        try {
            return circuitBreaker.executeSupplier(action);
        } catch (RuntimeException error) {
            if (error instanceof CallNotPermittedException) {
                log.atDebug().addKeyValue("operation", operation)
                        .log("Redis circuit breaker is open; using fallback");
            } else {
                log.atWarn().addKeyValue("operation", operation).setCause(error)
                        .log("Redis operation failed; using fallback");
            }
            return fallback.get();
        }
    }

    public void run(String operation, Runnable action, Runnable fallback) {
        execute(operation, () -> {
            action.run();
            return Boolean.TRUE;
        }, () -> {
            fallback.run();
            return Boolean.FALSE;
        });
    }
}
