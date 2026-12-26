package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.PlatformProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParameterRequest;

@Service
public class PlatformSettingsService {
    private final SsmClient ssm;
    private final PlatformProperties props;
    private final AwsResilience resilience;
    private final DemoActivityRecorder activity;
    private final ConcurrentHashMap<String, CachedParameter> cache = new ConcurrentHashMap<>();

    public PlatformSettingsService(SsmClient ssm, PlatformProperties props,
                                   AwsResilience resilience, DemoActivityRecorder activity) {
        this.ssm = ssm;
        this.props = props;
        this.resilience = resilience;
        this.activity = activity;
    }

    public Optional<String> getParameter(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        CachedParameter cached = cache.get(name);
        Instant now = Instant.now();
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return Optional.of(cached.value());
        }
        String stale = cached == null ? null : cached.value();
        String value = resilience.execute("ssm", "get parameter " + name, () -> {
            String current = ssm.getParameter(GetParameterRequest.builder().name(name).build())
                    .parameter().value();
            cache.put(name, new CachedParameter(current,
                    Instant.now().plus(props.ssm().cacheTtl())));
            return current;
        }, () -> stale);
        if (value == null) {
            return Optional.empty();
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("parameter", name);
        details.put("cached", cached != null);
        activity.success("ssm", "load parameter", "Parameter Store value loaded", details);
        return Optional.of(value);
    }

    public String notificationSubjectTemplate() {
        return getParameter(props.ssm().notificationSubjectTemplateParameter())
                .filter(value -> !value.isBlank())
                .orElse("Flash sale order {status} ({orderId})");
    }

    public ParametersResponse snapshot() {
        String quantityName = props.ssm().maxOrderQuantityParameter();
        String templateName = props.ssm().notificationSubjectTemplateParameter();
        Optional<String> quantity = getParameter(quantityName);
        Optional<String> template = getParameter(templateName);
        Integer parsedQuantity = quantity.map(PlatformSettingsService::parseInteger).orElse(null);
        String templateValue = template.orElse(null);
        boolean ok = parsedQuantity != null && templateValue != null && !templateValue.isBlank();
        return new ParametersResponse(ok, quantityName, parsedQuantity,
                templateName, templateValue, props.ssm().cacheTtl().toSeconds(),
                Instant.now());
    }

    public void clearCache() {
        cache.clear();
    }

    private static Integer parseInteger(String value) {
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private record CachedParameter(String value, Instant expiresAt) {
    }

    public record ParametersResponse(boolean ok, String maxOrderQuantityParameter,
                                     Integer maxOrderQuantity,
                                     String notificationSubjectTemplateParameter,
                                     String notificationSubjectTemplate,
                                     long cacheTtlSeconds, Instant checkedAt) {
    }
}
