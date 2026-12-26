package dev.we13ailab.flashsale;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.messaging.NotificationWorkConsumer;
import dev.we13ailab.flashsale.messaging.OrderWorkConsumer;
import dev.we13ailab.flashsale.messaging.OutboxPublisher;
import dev.we13ailab.flashsale.messaging.SqsMessenger;
import dev.we13ailab.flashsale.messaging.StatusEventMessage;
import dev.we13ailab.flashsale.messaging.TimelineWorkConsumer;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import dev.we13ailab.flashsale.service.CatalogService;
import dev.we13ailab.flashsale.service.OrderService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
        "spring.datasource.url=jdbc:h2:mem:phase4-floci;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "app.messaging.enabled=true",
        "app.messaging.provision-resources=true",
        "app.messaging.scheduling-enabled=false",
        "app.messaging.sqs.wait-time-ms=1000",
        "app.messaging.sns.wait-time-ms=1000",
        "app.redis.enabled=false"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class Phase4FlociIntegrationTest {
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

    @Autowired CatalogService catalog;
    @Autowired OrderService orders;
    @Autowired OutboxRepository outbox;
    @Autowired OutboxPublisher publisher;
    @Autowired OrderWorkConsumer orderWork;
    @Autowired TimelineWorkConsumer timelineWork;
    @Autowired NotificationWorkConsumer notificationWork;
    @Autowired SqsMessenger messenger;
    @Autowired MessagingProperties messaging;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void orderStatusFansOutToTimelineAndEmailAndInvoiceIsPresigned() throws Exception {
        Product product = catalog.create("phase4-sku-" + UUID.randomUUID(), "Phase 4 product", 1000);
        catalog.adjustStock(product.id(), 4);
        Order order = orders.create("phase4-customer", product.id(), 2,
                "phase4-key-" + UUID.randomUUID()).order();
        assertEquals(OrderStatus.PLACED, order.status());
        assertEquals(2, catalog.get(product.id()).availableQuantity());

        publisher.publishPending();
        orderWork.pollOnce();
        assertEquals(OrderStatus.CONFIRMED, orders.get(order.id()).status());
        publisher.publishPending();

        drainTimeline();
        drainNotifications();

        mvc.perform(get("/api/orders/" + order.id() + "/timeline"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].orderId").value(order.id()))
                .andExpect(jsonPath("$[0].status").value("PLACED"))
                .andExpect(jsonPath("$[1].status").value("CONFIRMED"));

        String sesCapture = sesCapture();
        assertTrue(sesCapture.contains(order.id()));
        long emailsForOrder = occurrences(sesCapture, order.id());

        var placedEvent = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtDesc(
                order.id(), "order.placed").orElseThrow();
        StatusEventMessage duplicate = new StatusEventMessage(placedEvent.getId(),
                "order.status.changed", order.id(), "PLACED", placedEvent.getCreatedAt().toEpochMilli());
        String duplicateBody = json.writeValueAsString(duplicate);
        assertTrue(messenger.send(messaging.sns().timelineQueue(), duplicateBody));
        assertTrue(messenger.send(messaging.sns().notificationQueue(), duplicateBody));
        timelineWork.pollOnce();
        notificationWork.pollOnce();

        mvc.perform(get("/api/orders/" + order.id() + "/timeline"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        assertEquals(emailsForOrder, occurrences(sesCapture(), order.id()));

        String invoiceBody = mvc.perform(post("/api/orders/" + order.id() + "/invoice"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").value(order.id()))
                .andExpect(jsonPath("$.objectKey").value("invoices/" + order.id() + ".json"))
                .andReturn().getResponse().getContentAsString();
        JsonNode invoice = json.readTree(invoiceBody);
        assertNotNull(invoice.get("createdAt"));

        String urlBody = mvc.perform(get("/api/orders/" + order.id() + "/invoice-url"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(order.id()))
                .andReturn().getResponse().getContentAsString();
        JsonNode urlJson = json.readTree(urlBody);
        String url = urlJson.get("url").asString();
        assertTrue(url.contains("X-Amz-Signature="));
        assertEquals(url, urlJson.get("presignedUrl").asString());

        HttpResponse<String> download = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, download.statusCode());
        assertTrue(download.body().contains(order.id()));
        assertTrue(download.body().contains("\"totalCents\":2000"));

        mvc.perform(post("/api/orders/" + order.id() + "/invoice"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.objectKey").value("invoices/" + order.id() + ".json"));
    }

    private void drainTimeline() {
        for (int attempt = 0; attempt < 3; attempt++) {
            timelineWork.pollOnce();
        }
    }

    private void drainNotifications() {
        for (int attempt = 0; attempt < 3; attempt++) {
            notificationWork.pollOnce();
        }
    }

    private String sesCapture() throws Exception {
        String endpoint = "http://" + floci.getHost() + ":" + floci.getMappedPort(4566);
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(endpoint + "/_aws/ses")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return response.body();
    }

    private static long occurrences(String text, String value) {
        long count = 0;
        int index = 0;
        while ((index = text.indexOf(value, index)) >= 0) {
            count++;
            index += value.length();
        }
        return count;
    }
}
