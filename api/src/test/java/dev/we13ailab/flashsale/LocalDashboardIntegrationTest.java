package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:dashboard-floci;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "app.messaging.enabled=true",
        "app.messaging.provision-resources=true",
        "app.messaging.scheduling-enabled=false",
        "app.messaging.sqs.wait-time-ms=1000",
        "app.messaging.sns.wait-time-ms=1000",
        "app.platform.provision-resources=true",
        "app.platform.load-secrets-on-startup=true",
        "app.platform.rds.managed=false",
        "app.redis.enabled=false"
})
@ActiveProfiles({"local", "test"})
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Testcontainers(disabledWithoutDocker = true)
class LocalDashboardIntegrationTest {
    @Container
    static final GenericContainer<?> floci = new GenericContainer<>(DockerImageName.parse("floci/floci:latest"))
            .withExposedPorts(4566)
            .waitingFor(Wait.forHttp("/_floci/health").forStatusCode(200));

    @DynamicPropertySource
    static void aws(DynamicPropertyRegistry registry) {
        String endpoint = "http://" + floci.getHost() + ":" + floci.getMappedPort(4566);
        registry.add("app.aws.endpoint", () -> endpoint);
        registry.add("app.aws.public-endpoint", () -> endpoint);
        registry.add("app.aws.access-key", () -> "test");
        registry.add("app.aws.secret-key", () -> "test");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    @Order(2)
    void dashboardAssetsAndOpenApiAreLocalOnly() throws Exception {
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/dashboard/index.html"));
        mvc.perform(get("/dashboard/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("FlashSale Cloud Lab")));
        mvc.perform(get("/dashboard/index.html"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("data-view=\"deployment\"")));
        mvc.perform(get("/dashboard/index.html"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Amazon Cognito")));
        mvc.perform(get("/dashboard/app.js"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/dev/dashboard/overview")));
        mvc.perform(get("/dashboard/styles.css"))
                .andExpect(status().isOk());

        String docs = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode paths = json.readTree(docs).get("paths");
        assertTrue(paths.has("/dev/dashboard/overview"));
        assertTrue(paths.has("/dev/dashboard/journey"));
        assertTrue(paths.has("/dev/probes/sqs"));
        assertTrue(paths.has("/dev/probes/sns"));
        assertTrue(paths.has("/dev/probes/sqs/redrive"));
        assertTrue(paths.has("/dev/probes/secrets"));
        assertTrue(paths.has("/dev/probes/parameters"));
        assertTrue(paths.has("/dev/probes/kms"));
        assertTrue(paths.has("/dev/probes/rds"));
        assertTrue(paths.has("/dev/probes/identity"));
        assertTrue(paths.has("/dev/dashboard/platform"));
        assertTrue(paths.has("/dev/dashboard/phase6"));
        assertTrue(paths.has("/dev/dashboard/deployment"));
        assertTrue(paths.has("/dev/dashboard/cognito/users"));
        assertTrue(paths.has("/dev/dashboard/cognito/token"));
    }

    @Test
    @Order(1)
    void journeyAndDashboardApisExerciseEveryAwsService() throws Exception {
        String journeyBody = mvc.perform(post("/dev/dashboard/journey")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"dashboard-test","productName":"Dashboard journey product",
                                 "priceCents":1999,"quantity":2}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode journey = json.readTree(journeyBody);
        assertTrue(journey.get("ok").asBoolean(), journeyBody);
        assertTrue(journey.get("steps").size() >= 8, journeyBody);
        assertTrue(journey.get("timeline").size() >= 2, journeyBody);
        assertTrue(journey.get("emails").size() >= 1, journeyBody);
        assertNotNull(journey.get("invoice").get("objectKey").asString());
        assertTrue(journey.get("invoiceUrl").get("presignedUrl").asString().contains("X-Amz-Signature="));
        String orderId = journey.get("order").get("id").asString();
        String invoiceKey = journey.get("invoice").get("objectKey").asString();

        JsonNode overview = getJson("/dev/dashboard/overview");
        assertTrue(overview.get("counts").get("orders").asLong() >= 1);
        assertTrue(overview.get("counts").get("invoices").asLong() >= 1);
        assertTrue(overview.get("messagingEnabled").asBoolean());
        assertEquals(19, overview.get("services").size());
        List<String> serviceIds = overview.get("services").valueStream()
                .map(service -> service.get("id").asString()).toList();
        assertTrue(serviceIds.containsAll(List.of("api", "mysql", "redis", "sqs", "sns", "dynamodb",
                "s3", "ses", "rds", "secretsmanager", "ssm", "kms", "iam", "eventbridge", "cognito",
                "cloudwatch", "ecr", "eks", "helm")), serviceIds.toString());

        JsonNode phase6 = getJson("/dev/dashboard/phase6");
        assertFalse(phase6.get("expiry").get("enabled").asBoolean());
        JsonNode deployment = getJson("/dev/dashboard/deployment");
        assertFalse(deployment.get("enabled").asBoolean());

        JsonNode sqs = getJson("/dev/dashboard/sqs");
        List<String> queueNames = sqs.get("queues").valueStream()
                .map(queue -> queue.get("name").asString()).toList();
        assertTrue(queueNames.containsAll(List.of("order-work", "order-work-dlq",
                "timeline-work", "timeline-work-dlq", "notification-work", "notification-work-dlq")), queueNames.toString());
        JsonNode orderWork = sqs.get("queues").valueStream()
                .filter(queue -> "order-work".equals(queue.get("name").asString()))
                .findFirst().orElseThrow();
        assertEquals("order-work-dlq", orderWork.get("deadLetterTarget").asString());
        assertTrue(orderWork.get("redrivePolicy").asString().contains("order-work-dlq"));

        JsonNode sns = getJson("/dev/dashboard/sns");
        assertEquals("order-events", sns.get("topicName").asString());
        assertTrue(sns.get("subscriptions").size() >= 2, sns.toString());

        JsonNode dynamodb = getJson("/dev/dashboard/dynamodb");
        assertEquals("order-timeline", dynamodb.get("tableName").asString());
        assertTrue(dynamodb.get("recentItems").size() >= 2);

        JsonNode timeline = getJson("/dev/dashboard/dynamodb/timeline?orderId=" + orderId);
        assertTrue(timeline.size() >= 2);
        assertEquals("PLACED", timeline.get(0).get("status").asString());
        assertEquals("CONFIRMED", timeline.get(timeline.size() - 1).get("status").asString());

        String probeBody = mvc.perform(post("/dev/dashboard/dynamodb/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"dynamo-probe-order\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(json.readTree(probeBody).get("ok").asBoolean());

        JsonNode s3 = getJson("/dev/dashboard/s3");
        assertEquals("flashsale-documents", s3.get("bucket").asString());
        assertTrue(s3.get("objects").size() >= 1);
        assertTrue(s3.get("objects").valueStream()
                .anyMatch(object -> invoiceKey.equals(object.get("key").asString())));

        String uploadBody = mvc.perform(post("/dev/dashboard/s3/probe"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode upload = json.readTree(uploadBody);
        assertTrue(upload.get("ok").asBoolean());
        assertTrue(upload.get("data").get("presignedUrl").asString().contains("X-Amz-Signature="));

        JsonNode ses = getJson("/dev/dashboard/ses");
        assertTrue(ses.get("capturedEmails").size() >= 1);
        String emailBody = mvc.perform(post("/dev/dashboard/ses/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"toAddress":"dashboard@example.com","subject":"Dashboard SES probe","message":"hello"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(json.readTree(emailBody).get("ok").asBoolean());

        JsonNode activity = getJson("/dev/dashboard/activity?limit=100");
        assertTrue(activity.size() > 0);
        assertTrue(activity.valueStream().anyMatch(entry -> "dynamodb".equals(entry.get("service").asString())));
        mvc.perform(delete("/dev/dashboard/activity")).andExpect(status().isNoContent());
        assertEquals(0, getJson("/dev/dashboard/activity").size());

        for (String worker : List.of("outbox", "order", "timeline", "notification")) {
            mvc.perform(post("/dev/dashboard/workers/" + worker))
                    .andExpect(status().isOk());
        }

        JsonNode secrets = getJson("/dev/probes/secrets");
        assertTrue(secrets.get("ok").asBoolean(), secrets.toString());
        assertEquals(2, secrets.get("secrets").size());
        assertTrue(secrets.get("secrets").valueStream().allMatch(secret -> secret.get("read").asBoolean()));
        assertFalse(secrets.toString().contains("local-only-password"));
        assertFalse(secrets.toString().contains("local-signing-key"));

        JsonNode parameters = getJson("/dev/probes/parameters");
        assertTrue(parameters.get("ok").asBoolean(), parameters.toString());
        assertEquals(5, parameters.get("maxOrderQuantity").asInt());
        assertTrue(parameters.get("notificationSubjectTemplate").asString().contains("{status}"));

        String kmsBody = mvc.perform(post("/dev/probes/kms"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode kms = json.readTree(kmsBody);
        assertTrue(kms.get("ok").asBoolean(), kmsBody);
        assertTrue(kms.get("encryptDecryptVerified").asBoolean());
        assertTrue(kms.get("encryptedObjectVerified").asBoolean());
        assertTrue(kms.get("objectKey").asString().startsWith("probes/kms-"));

        JsonNode identity = getJson("/dev/probes/identity");
        assertTrue(identity.get("caller").get("available").asBoolean(), identity.toString());
        assertNotNull(identity.get("caller").get("account").asString());
        assertEquals(3, identity.get("roles").size());
        assertTrue(identity.get("roles").valueStream().allMatch(role -> role.get("available").asBoolean()));

        JsonNode platform = getJson("/dev/dashboard/platform");
        assertTrue(platform.get("provisionResources").asBoolean());
        assertFalse(platform.get("rds").get("available").asBoolean());
        assertTrue(platform.get("secrets").get("ok").asBoolean());
        assertTrue(platform.get("parameters").get("ok").asBoolean());
        assertTrue(platform.get("kms").get("available").asBoolean());
        assertTrue(platform.get("identity").get("available").asBoolean());
        assertEquals(3, platform.get("roles").size());

        JsonNode rds = getJson("/dev/probes/rds");
        assertFalse(rds.get("available").asBoolean());
        assertEquals("flashsale-db", rds.get("instanceIdentifier").asString());
    }

    @Test
    @Order(3)
    void snsProbeFansOutWhenWorkersPoll() throws Exception {
        String publishBody = mvc.perform(post("/dev/probes/sns")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"sns-probe-order\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode published = json.readTree(publishBody);
        assertTrue(published.get("published").asBoolean());
        String eventId = published.get("eventId").asString();

        JsonNode status = null;
        for (int attempt = 0; attempt < 5; attempt++) {
            mvc.perform(post("/dev/dashboard/workers/timeline")).andExpect(status().isOk());
            mvc.perform(post("/dev/dashboard/workers/notification")).andExpect(status().isOk());
            status = getJson("/dev/probes/sns/" + eventId);
            if (status.get("timelineProjected").asBoolean() && status.get("emailSent").asBoolean()) {
                break;
            }
        }
        assertNotNull(status);
        assertTrue(status.get("timelineProjected").asBoolean(), status.toString());
        assertTrue(status.get("emailSent").asBoolean(), status.toString());

        String failingBody = mvc.perform(post("/dev/probes/sqs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fail\":true}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode failing = json.readTree(failingBody);
        assertTrue(failing.get("sent").asBoolean());
        assertFalse(getJson("/dev/probes/sqs/" + failing.get("correlationId").asString())
                .get("received").asBoolean());

        mvc.perform(post("/dev/probes/sqs/redrive"))
                .andExpect(status().isOk());
    }

    private JsonNode getJson(String path) throws Exception {
        String body = mvc.perform(get(path))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }
}
