package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.AwsProperties;
import dev.we13ailab.flashsale.config.Phase6Properties;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.Optional;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.CreateUserPoolClientRequest;
import software.amazon.awssdk.services.cognitoidentityprovider.model.CreateUserPoolRequest;
import software.amazon.awssdk.services.cognitoidentityprovider.model.ExplicitAuthFlowsType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.ListUserPoolClientsRequest;
import software.amazon.awssdk.services.cognitoidentityprovider.model.ListUserPoolsRequest;
import tools.jackson.databind.ObjectMapper;

@Service
public class CognitoService {
    private final CognitoIdentityProviderClient cognito;
    private final Phase6Properties properties;
    private final AwsProperties aws;
    private final AwsResilience resilience;
    private final ObjectMapper json;
    private volatile IdentitySettings cachedSettings;

    public CognitoService(CognitoIdentityProviderClient cognito, Phase6Properties properties,
                          AwsProperties aws, AwsResilience resilience, ObjectMapper json) {
        this.cognito = cognito;
        this.properties = properties;
        this.aws = aws;
        this.resilience = resilience;
        this.json = json;
    }

    public IdentitySettings identitySettings() {
        IdentitySettings current = cachedSettings;
        if (current != null) {
            return current;
        }
        Phase6Properties.Cognito config = properties.cognito();
        if (!config.enabled()) {
            throw new IllegalStateException("Cognito authentication is disabled");
        }
        String userPoolId = configuredOrProvisionedPoolId(config);
        String appClientId = configuredOrProvisionedClientId(config, userPoolId);
        current = aws.hasEndpointOverride()
                ? localDiscoverySettings(userPoolId, appClientId)
                : awsIdentitySettings(userPoolId, appClientId);
        cachedSettings = current;
        return current;
    }

    private IdentitySettings localDiscoverySettings(String userPoolId, String appClientId) {
        String discoveryUri = trimTrailingSlash(aws.endpoint()) + "/" + userPoolId
                + "/.well-known/openid-configuration";
        try {
            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create(discoveryUri)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Cognito discovery returned HTTP " + response.statusCode());
            }
            var discovery = json.readTree(response.body());
            var issuerNode = discovery.get("issuer");
            var jwksNode = discovery.get("jwks_uri");
            String issuer = issuerNode == null || issuerNode.isNull() ? null : issuerNode.asString();
            String jwksUri = jwksNode == null || jwksNode.isNull() ? null : jwksNode.asString();
            if (issuer == null || issuer.isBlank() || jwksUri == null || jwksUri.isBlank()) {
                throw new IllegalStateException("Cognito discovery is missing issuer or jwks_uri");
            }
            URI discoveredJwks = URI.create(jwksUri);
            URI endpoint = URI.create(aws.endpoint());
            URI reachableJwks = new URI(endpoint.getScheme(), null, endpoint.getHost(), endpoint.getPort(),
                    discoveredJwks.getPath(), discoveredJwks.getQuery(), null);
            return new IdentitySettings(userPoolId, appClientId, issuer, reachableJwks.toString());
        } catch (IOException | InterruptedException | URISyntaxException error) {
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("Unable to load local Cognito discovery document", error);
        }
    }

    private IdentitySettings awsIdentitySettings(String userPoolId, String appClientId) {
        String issuer = "https://cognito-idp." + aws.region() + ".amazonaws.com/" + userPoolId;
        return new IdentitySettings(userPoolId, appClientId, issuer,
                issuer + "/.well-known/jwks.json");
    }

    private String configuredOrProvisionedPoolId(Phase6Properties.Cognito config) {
        if (config.userPoolId() != null && !config.userPoolId().isBlank()) {
            return config.userPoolId().trim();
        }
        if (!properties.provisionResources()) {
            throw new IllegalStateException("COGNITO_USER_POOL_ID is required when Cognito provisioning is disabled");
        }
        return resilience.executeRequired("cognito", "ensure user pool", () -> {
            Optional<String> existing = cognito.listUserPools(ListUserPoolsRequest.builder()
                            .maxResults(60)
                            .build()).userPools().stream()
                    .filter(pool -> config.userPoolName().equals(pool.name()))
                    .map(pool -> pool.id())
                    .findFirst();
            return existing.orElseGet(() -> cognito.createUserPool(CreateUserPoolRequest.builder()
                    .poolName(config.userPoolName())
                    .autoVerifiedAttributesWithStrings("email")
                    .build()).userPool().id());
        });
    }

    private String configuredOrProvisionedClientId(Phase6Properties.Cognito config, String userPoolId) {
        if (config.appClientId() != null && !config.appClientId().isBlank()) {
            return config.appClientId().trim();
        }
        if (!properties.provisionResources()) {
            return null;
        }
        return resilience.executeRequired("cognito", "ensure app client", () -> {
            Optional<String> existing = cognito.listUserPoolClients(ListUserPoolClientsRequest.builder()
                            .userPoolId(userPoolId)
                            .maxResults(60)
                            .build()).userPoolClients().stream()
                    .filter(client -> config.appClientName().equals(client.clientName()))
                    .map(client -> client.clientId())
                    .findFirst();
            return existing.orElseGet(() -> cognito.createUserPoolClient(CreateUserPoolClientRequest.builder()
                    .userPoolId(userPoolId)
                    .clientName(config.appClientName())
                    .generateSecret(false)
                    .explicitAuthFlows(ExplicitAuthFlowsType.ALLOW_USER_PASSWORD_AUTH,
                            ExplicitAuthFlowsType.ALLOW_USER_SRP_AUTH,
                            ExplicitAuthFlowsType.ALLOW_REFRESH_TOKEN_AUTH)
                    .build()).userPoolClient().clientId());
        });
    }

    private static String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public record IdentitySettings(String userPoolId, String appClientId, String issuer, String jwksUri) {
    }
}
