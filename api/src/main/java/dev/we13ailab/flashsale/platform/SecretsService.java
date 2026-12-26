package dev.we13ailab.flashsale.platform;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.CreateSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.ResourceExistsException;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;
import tools.jackson.databind.ObjectMapper;

@Service
public class SecretsService {
    private static final Logger log = LoggerFactory.getLogger(SecretsService.class);
    private final SecretsManagerClient secrets;
    private final ObjectMapper json;
    private final AwsResilience resilience;
    private final ConcurrentHashMap<String, Boolean> startupReads = new ConcurrentHashMap<>();

    public SecretsService(SecretsManagerClient secrets, ObjectMapper json, AwsResilience resilience) {
        this.secrets = secrets;
        this.json = json;
        this.resilience = resilience;
    }

    public Optional<String> readString(String secretId) {
        if (secretId == null || secretId.isBlank()) {
            return Optional.empty();
        }
        String value = resilience.executeRequired("secretsmanager", "read secret " + secretId, () -> {
            try {
                return secrets.getSecretValue(GetSecretValueRequest.builder()
                        .secretId(secretId).build()).secretString();
            } catch (ResourceNotFoundException missing) {
                return null;
            }
        });
        return Optional.ofNullable(value);
    }

    public Map<String, String> readJsonFields(String secretId) {
        String value = readString(secretId)
                .orElseThrow(() -> new IllegalStateException("Secret is missing: " + secretId));
        try {
            Map<String, String> fields = new LinkedHashMap<>();
            var root = json.readTree(value);
            root.properties().forEach(entry -> {
                if (!entry.getValue().isNull()) {
                    fields.put(entry.getKey(), entry.getValue().asString());
                }
            });
            return fields;
        } catch (RuntimeException invalid) {
            throw new IllegalStateException("Secret does not contain valid JSON fields: " + secretId, invalid);
        }
    }

    public void ensureSecret(String secretId, Map<String, String> fields) {
        boolean created = resilience.executeRequired("secretsmanager", "create secret " + secretId, () -> {
            try {
                secrets.createSecret(CreateSecretRequest.builder()
                        .name(secretId)
                        .secretString(json.writeValueAsString(fields))
                        .build());
                return true;
            } catch (ResourceExistsException exists) {
                return false;
            }
        });
        if (created) {
            log.atInfo().addKeyValue("secretId", secretId).log("Provisioned local secret metadata");
        }
    }

    public boolean loadAtStartup(String secretId) {
        try {
            boolean readable = readString(secretId).isPresent();
            startupReads.put(secretId, readable);
            if (readable) {
                log.atInfo().addKeyValue("secretId", secretId).log("Loaded secret at startup");
            } else {
                log.atWarn().addKeyValue("secretId", secretId).log("Configured secret was not found at startup");
            }
            return readable;
        } catch (RuntimeException error) {
            startupReads.put(secretId, false);
            throw new IllegalStateException("Unable to read configured secret at startup: " + secretId, error);
        }
    }

    public boolean wasReadAtStartup(String secretId) {
        return Boolean.TRUE.equals(startupReads.get(secretId));
    }
}
