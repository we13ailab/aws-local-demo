package dev.we13ailab.flashsale.resilience;

import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class AwsResilience {
    private static final Logger log = LoggerFactory.getLogger(AwsResilience.class);
    private final CircuitBreakerRegistry registry;
    private final DemoActivityRecorder activity;

    public AwsResilience(CircuitBreakerRegistry registry, DemoActivityRecorder activity) {
        this.registry = registry;
        this.activity = activity;
    }

    public <T> T execute(String breaker, String operation, Supplier<T> action, Supplier<T> fallback) {
        CircuitBreaker circuitBreaker = registry.circuitBreaker(breaker);
        try {
            return circuitBreaker.executeSupplier(action);
        } catch (RuntimeException error) {
            if (error instanceof CallNotPermittedException) {
                log.atDebug().addKeyValue("operation", operation).addKeyValue("breaker", breaker)
                        .log("AWS circuit breaker is open; using fallback");
            } else {
                log.atWarn().addKeyValue("operation", operation).addKeyValue("breaker", breaker)
                        .setCause(error).log("AWS call failed; using fallback");
            }
            recordFailure(breaker, operation, error);
            return fallback.get();
        }
    }

    public <T> T executeRequired(String breaker, String operation, Supplier<T> action) {
        CircuitBreaker circuitBreaker = registry.circuitBreaker(breaker);
        try {
            return circuitBreaker.executeSupplier(action);
        } catch (RuntimeException error) {
            log.atWarn().addKeyValue("operation", operation).addKeyValue("breaker", breaker)
                    .setCause(error).log("Required AWS call failed");
            recordFailure(breaker, operation, error);
            throw error;
        }
    }

    private void recordFailure(String breaker, String operation, RuntimeException error) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("breaker", breaker);
        details.put("operation", operation);
        details.put("error", error.getClass().getSimpleName());
        if (error.getMessage() != null && !error.getMessage().isBlank()) {
            details.put("reason", error.getMessage());
        }
        activity.record(serviceName(breaker), "AWS call", "fallback",
                "AWS call failed; safe fallback used", details);
    }

    private static String serviceName(String breaker) {
        return switch (breaker.toLowerCase(Locale.ROOT)) {
            case "sqs" -> "sqs";
            case "sns" -> "sns";
            case "dynamodb" -> "dynamodb";
            case "s3" -> "s3";
            case "ses" -> "ses";
            case "rds" -> "rds";
            case "secretsmanager" -> "secretsmanager";
            case "ssm" -> "ssm";
            case "kms" -> "kms";
            case "iam" -> "iam";
            case "sts" -> "sts";
            case "eventbridge" -> "eventbridge";
            case "cognito" -> "cognito";
            case "cloudwatchlogs" -> "cloudwatchlogs";
            case "ecr" -> "ecr";
            case "eks" -> "eks";
            default -> breaker;
        };
    }
}
