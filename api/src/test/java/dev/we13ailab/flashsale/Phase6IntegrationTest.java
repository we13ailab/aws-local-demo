package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.we13ailab.flashsale.messaging.ReservationExpiryConsumer;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.platform.CognitoService;
import dev.we13ailab.flashsale.service.CatalogService;
import dev.we13ailab.flashsale.service.OrderService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AdminConfirmSignUpRequest;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AuthFlowType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.InitiateAuthRequest;
import software.amazon.awssdk.services.cognitoidentityprovider.model.SignUpRequest;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AttributeType;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatchlogs.model.GetLogEventsRequest;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:phase6;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "app.messaging.enabled=false",
        "app.messaging.scheduling-enabled=false",
        "app.messaging.provision-resources=true",
        "app.platform.provision-resources=false",
        "app.platform.load-secrets-on-startup=false",
        "app.platform.rds.managed=false",
        "app.phase6.provision-resources=true",
        "app.phase6.expiry.enabled=true",
        "app.phase6.expiry.reservation-ttl=0s",
        "app.phase6.expiry.schedule-expression=rate(1 minute)",
        "app.phase6.cognito.enabled=true",
        "app.phase6.cognito.user-pool-name=phase6-pool",
        "app.phase6.cognito.app-client-name=phase6-client",
        "app.redis.enabled=false"
})
@ActiveProfiles({"local", "test"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class Phase6IntegrationTest {
    @Container
    static final GenericContainer<?> floci = new GenericContainer<>(DockerImageName.parse("floci/floci:latest"))
            .withExposedPorts(4566)
            .withFileSystemBind("/var/run/docker.sock", "/var/run/docker.sock")
            .withEnv("FLOCI_HOSTNAME", "floci")
            .withEnv("FLOCI_SERVICES_DOCKER_NETWORK", "bridge")
            .waitingFor(Wait.forHttp("/_floci/health").forPort(4566).forStatusCode(200));

    @DynamicPropertySource
    static void aws(DynamicPropertyRegistry registry) {
        String endpoint = "http://" + floci.getHost() + ":" + floci.getMappedPort(4566);
        registry.add("app.aws.endpoint", () -> endpoint);
        registry.add("app.aws.public-endpoint", () -> endpoint);
        registry.add("app.aws.access-key", () -> "test");
        registry.add("app.aws.secret-key", () -> "test");
    }

    @Autowired CognitoService cognitoService;
    @Autowired CognitoIdentityProviderClient cognito;
    @Autowired JwtDecoder decoder;
    @Autowired EventBridgeClient events;
    @Autowired CloudWatchLogsClient cloudWatchLogs;
    @Autowired CatalogService catalog;
    @Autowired OrderService orders;
    @Autowired ReservationExpiryConsumer expiryConsumer;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void cognitoProtectsOrderOwnershipAndEventBridgeExpiryRestoresStock() throws Exception {
        var identity = cognitoService.identitySettings();
        assertNotNull(identity.userPoolId());
        assertNotNull(identity.appClientId());
        assertTrue(events.listRules(request -> request.namePrefix("flashsale-reservation-expiry"))
                .rules().stream().anyMatch(rule -> "flashsale-reservation-expiry".equals(rule.name())));
        assertEquals(1, events.listTargetsByRule(request -> request.rule("flashsale-reservation-expiry"))
                .targets().size());

        JsonNode phase6Overview = json.readTree(mvc.perform(get("/dev/dashboard/phase6"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertTrue(phase6Overview.get("expiry").get("rule").get("available").asBoolean());
        assertEquals(identity.userPoolId(), phase6Overview.get("cognito").get("userPoolId").asString());

        String firstUsername = "buyer-one-" + UUID.randomUUID();
        String firstPassword = "Strong-test-Password-123!";
        String signupBody = json.writeValueAsString(Map.of("username", firstUsername,
                "email", firstUsername + "@example.test", "password", firstPassword));
        JsonNode signUp = json.readTree(mvc.perform(post("/dev/dashboard/cognito/users")
                        .contentType(MediaType.APPLICATION_JSON).content(signupBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        mvc.perform(post("/dev/dashboard/cognito/users/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", firstUsername))))
                .andExpect(status().isOk());
        JsonNode access = json.readTree(mvc.perform(post("/dev/dashboard/cognito/token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", firstUsername,
                                "password", firstPassword))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals(signUp.get("userSub").asString(), decoder.decode(access.get("value").asString()).getSubject());
        String firstToken = access.get("value").asString();
        String secondToken = signIn(identity.userPoolId(), identity.appClientId(), "buyer-two-" + UUID.randomUUID());
        Jwt firstJwt = decoder.decode(firstToken);
        Product product = catalog.create("phase6-" + UUID.randomUUID(), "Phase 6", 1000);
        catalog.adjustStock(product.id(), 1);
        String orderBody = json.writeValueAsString(Map.of(
                "customerId", firstJwt.getSubject(), "productId", product.id(), "quantity", 1));
        String orderResponse = mvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + firstToken)
                        .header("Idempotency-Key", "phase6-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode order = json.readTree(orderResponse);
        String orderId = order.get("id").asString();

        mvc.perform(get("/api/orders/" + orderId)
                        .header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isOk());
        mvc.perform(get("/api/orders/" + orderId)
                        .header("Authorization", "Bearer " + secondToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/" + orderId))
                .andExpect(status().isUnauthorized());

        String orderPath = "/api/orders/" + orderId;
        for (MockHttpServletRequestBuilder request : List.of(
                get(orderPath + "/timeline"), post(orderPath + "/invoice"), get(orderPath + "/invoice-url"))) {
            mvc.perform(request.header("Authorization", "Bearer " + secondToken))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(403));
        }
        mvc.perform(get(orderPath + "/timeline").header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
        mvc.perform(post(orderPath + "/invoice").header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.objectKey").value("invoices/" + orderId + ".json"));
        mvc.perform(post(orderPath + "/invoice").header("Authorization", "Bearer " + secondToken))
                .andExpect(status().isForbidden());
        mvc.perform(get(orderPath + "/invoice-url").header("Authorization", "Bearer " + secondToken))
                .andExpect(status().isForbidden());
        mvc.perform(get(orderPath + "/invoice-url").header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.presignedUrl").isNotEmpty());
        mvc.perform(get(orderPath + "/invoice-url"))
                .andExpect(status().isUnauthorized());

        String logProbeBody = mvc.perform(post("/dev/probes/cloudwatch"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode logProbe = json.readTree(logProbeBody);
        String logGroup = logProbe.get("logGroup").asString();
        String logStream = logProbe.get("logStream").asString();
        String logEventId = logProbe.get("eventId").asString();
        assertTrue(cloudWatchLogs.getLogEvents(GetLogEventsRequest.builder()
                        .logGroupName(logGroup)
                        .logStreamName(logStream)
                        .startFromHead(true)
                        .build()).events().stream()
                .anyMatch(event -> event.message().contains(logEventId)));

        mvc.perform(post("/dev/dashboard/phase6/expiry/trigger"))
                .andExpect(status().isOk());
        assertEquals(1, expiryConsumer.pollOnce());
        assertEquals(OrderStatus.EXPIRED, orders.get(orderId).status());
        assertEquals(1, catalog.get(product.id()).availableQuantity());
    }

    private String signIn(String userPoolId, String clientId, String username) {
        String password = "Strong-test-Password-123!";
        cognito.signUp(SignUpRequest.builder()
                .clientId(clientId)
                .username(username)
                .password(password)
                .userAttributes(AttributeType.builder()
                        .name("email")
                        .value(username + "@example.test")
                        .build())
                .build());
        cognito.adminConfirmSignUp(AdminConfirmSignUpRequest.builder()
                .userPoolId(userPoolId)
                .username(username)
                .build());
        return cognito.initiateAuth(InitiateAuthRequest.builder()
                        .authFlow(AuthFlowType.USER_PASSWORD_AUTH)
                        .clientId(clientId)
                        .authParameters(Map.of("USERNAME", username, "PASSWORD", password))
                        .build())
                .authenticationResult().accessToken();
    }
}
