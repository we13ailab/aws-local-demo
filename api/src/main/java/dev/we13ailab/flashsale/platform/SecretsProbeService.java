package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.PlatformProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class SecretsProbeService {
    private final SecretsService secrets;
    private final PlatformProperties props;
    private final AwsResilience resilience;
    private final DemoActivityRecorder activity;

    public SecretsProbeService(SecretsService secrets, PlatformProperties props,
                               AwsResilience resilience, DemoActivityRecorder activity) {
        this.secrets = secrets;
        this.props = props;
        this.resilience = resilience;
        this.activity = activity;
    }

    public SecretsProbeResponse probe() {
        List<SecretStatus> statuses = new ArrayList<>();
        boolean ok = true;
        for (String secretId : configuredSecretIds()) {
            boolean readable = resilience.execute("secretsmanager", "read secret " + secretId,
                    () -> secrets.readString(secretId).isPresent(), () -> false);
            ok = ok && readable;
            statuses.add(new SecretStatus(secretId, readable,
                    secrets.wasReadAtStartup(secretId)));
        }
        if (ok) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("secrets", statuses.stream().map(SecretStatus::secretId).toList());
            activity.success("secretsmanager", "probe secrets",
                    "Configured secrets are readable; values are never returned", details);
        }
        return new SecretsProbeResponse(ok, List.copyOf(statuses), Instant.now());
    }

    public SecretsProbeResponse status() {
        List<SecretStatus> statuses = configuredSecretIds().stream()
                .map(id -> new SecretStatus(id, secrets.wasReadAtStartup(id),
                        secrets.wasReadAtStartup(id)))
                .toList();
        boolean ok = statuses.stream().allMatch(SecretStatus::read);
        return new SecretsProbeResponse(ok, statuses, Instant.now());
    }

    private List<String> configuredSecretIds() {
        List<String> ids = new ArrayList<>();
        if (props.secrets().dbSecretId() != null && !props.secrets().dbSecretId().isBlank()) {
            ids.add(props.secrets().dbSecretId());
        }
        if (props.secrets().signingSecretId() != null && !props.secrets().signingSecretId().isBlank()) {
            ids.add(props.secrets().signingSecretId());
        }
        return ids;
    }

    public record SecretStatus(String secretId, boolean read, boolean loadedAtStartup) {
    }

    public record SecretsProbeResponse(boolean ok, List<SecretStatus> secrets, Instant checkedAt) {
    }
}
