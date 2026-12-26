package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiDocsContractTest {
    private static final List<String> API_PATHS = List.of(
            "/api/products",
            "/api/products/{id}",
            "/api/inventory/{id}/adjustments",
            "/api/orders",
            "/api/orders/{id}",
            "/api/orders/{id}/cancel",
            "/api/orders/{id}/timeline",
            "/api/orders/{id}/invoice",
            "/api/orders/{id}/invoice-url");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void openApiDescribesAllApiEndpointsAndHidesLocalDiagnosticsOutsideLocalProfile() throws Exception {
        String body = mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode doc = json.readTree(body);
        assertTrue(doc.get("openapi").asString().startsWith("3."));
        JsonNode paths = doc.get("paths");
        for (String path : API_PATHS) {
            assertTrue(paths.has(path), "Missing OpenAPI path " + path);
        }
        assertTrue(!paths.has("/dev/probes/redis"), "Local probes must not appear outside local profile");
        assertTrue(!paths.has("/dev/dashboard/overview"), "Dashboard APIs must not appear outside local profile");
    }

    @Test
    void postmanCollectionCoversEveryApiAndLocalDiagnosticEndpoint() throws IOException {
        Path root = postmanRoot();
        Path collectionFile = root.resolve("FlashSale-Local.postman_collection.json");
        Path environmentFile = root.resolve("FlashSale-Local.postman_environment.json");
        String collectionText = Files.readString(collectionFile);
        JsonNode collection = json.readTree(collectionText);
        JsonNode environment = json.readTree(Files.readString(environmentFile));

        assertTrue(collection.get("info").get("schema").asString().contains("collection/v2.1.0"));
        assertTrue(environment.get("values").isArray());
        List<String> requiredUrls = List.of(
                "{{baseUrl}}/actuator/health",
                "{{baseUrl}}/v3/api-docs",
                "{{baseUrl}}/api/products",
                "{{baseUrl}}/api/products/{{productId}}",
                "{{baseUrl}}/api/inventory/{{productId}}/adjustments",
                "{{baseUrl}}/api/orders",
                "{{baseUrl}}/api/orders/{{orderId}}",
                "{{baseUrl}}/api/orders/{{orderId}}/cancel",
                "{{baseUrl}}/api/orders/{{orderId}}/timeline",
                "{{baseUrl}}/api/orders/{{orderId}}/invoice",
                "{{baseUrl}}/api/orders/{{orderId}}/invoice-url",
                "{{baseUrl}}/dev/probes/redis",
                "{{baseUrl}}/dev/probes/sqs",
                "{{baseUrl}}/dev/probes/sqs/{{sqsProbeId}}",
                "{{baseUrl}}/dev/probes/sqs/redrive",
                "{{baseUrl}}/dev/probes/sns",
                "{{baseUrl}}/dev/probes/sns/{{snsEventId}}",
                "{{baseUrl}}/dev/probes/secrets",
                "{{baseUrl}}/dev/probes/parameters",
                "{{baseUrl}}/dev/probes/kms",
                "{{baseUrl}}/dev/probes/rds",
                "{{baseUrl}}/dev/probes/identity",
                "{{baseUrl}}/dev/probes/cloudwatch",
                "{{baseUrl}}/dev/dashboard/overview",
                "{{baseUrl}}/dev/dashboard/activity?limit=80",
                "{{baseUrl}}/dev/dashboard/sqs",
                "{{baseUrl}}/dev/dashboard/sns",
                "{{baseUrl}}/dev/dashboard/dynamodb",
                "{{baseUrl}}/dev/dashboard/dynamodb/timeline?orderId={{orderId}}",
                "{{baseUrl}}/dev/dashboard/dynamodb/probe",
                "{{baseUrl}}/dev/dashboard/s3",
                "{{baseUrl}}/dev/dashboard/s3/probe",
                "{{baseUrl}}/dev/dashboard/s3/invoice",
                "{{baseUrl}}/dev/dashboard/ses",
                "{{baseUrl}}/dev/dashboard/ses/probe",
                "{{baseUrl}}/dev/dashboard/workers/outbox",
                "{{baseUrl}}/dev/dashboard/workers/order",
                "{{baseUrl}}/dev/dashboard/workers/timeline",
                "{{baseUrl}}/dev/dashboard/workers/notification",
                "{{baseUrl}}/dev/dashboard/journey",
                "{{baseUrl}}/dev/dashboard/platform",
                "{{baseUrl}}/dev/dashboard/phase6",
                "{{baseUrl}}/dev/dashboard/phase6/expiry/trigger",
                "{{baseUrl}}/dev/dashboard/cognito/users",
                "{{baseUrl}}/dev/dashboard/cognito/users/confirm",
                "{{baseUrl}}/dev/dashboard/cognito/token",
                "{{baseUrl}}/dev/dashboard/deployment");
        for (String url : requiredUrls) {
            assertTrue(collectionText.contains(url), "Postman collection missing " + url);
        }
        assertTrue(collectionText.contains("\"method\": \"DELETE\""));
        assertTrue(collectionText.contains("/dev/dashboard/activity"));
    }

    private static Path postmanRoot() throws IOException {
        Path fromModule = Path.of("..", "postman");
        if (Files.isDirectory(fromModule)) {
            return fromModule;
        }
        Path fromRoot = Path.of("postman");
        if (Files.isDirectory(fromRoot)) {
            return fromRoot;
        }
        throw new IOException("Could not locate postman/ directory");
    }
}
