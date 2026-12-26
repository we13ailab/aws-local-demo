package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.we13ailab.flashsale.messaging.AwsResourceIdentifiers;
import dev.we13ailab.flashsale.messaging.OrderWorkConsumer;
import dev.we13ailab.flashsale.messaging.OutboxPublisher;
import dev.we13ailab.flashsale.messaging.QueueEventMessage;
import dev.we13ailab.flashsale.messaging.SqsMessenger;
import dev.we13ailab.flashsale.messaging.SqsProbeResponse;
import dev.we13ailab.flashsale.messaging.SqsProbeService;
import dev.we13ailab.flashsale.messaging.SqsRedriveResponse;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import dev.we13ailab.flashsale.service.CatalogService;
import dev.we13ailab.flashsale.service.OrderService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:phase3-floci;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "app.messaging.enabled=true",
        "app.messaging.provision-resources=true",
        "app.messaging.scheduling-enabled=false",
        "app.messaging.sqs.max-receive-count=2",
        "app.messaging.sqs.retry-delay-ms=0",
        "app.messaging.sqs.wait-time-ms=1000",
        "app.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class SqsFlociIntegrationTest {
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
    @Autowired OrderWorkConsumer worker;
    @Autowired SqsProbeService probes;
    @Autowired SqsMessenger messenger;
    @Autowired AwsResourceIdentifiers identifiers;
    @Autowired SqsClient sqs;
    @Autowired ObjectMapper json;

    @Test
    void outboxPublishesWorkAndWorkerIsIdempotent() {
        Product product = catalog.create("sqs-sku-" + UUID.randomUUID(), "SQS product", 1250);
        catalog.adjustStock(product.id(), 3);
        Order order = orders.create("sqs-customer", product.id(), 2,
                "sqs-key-" + UUID.randomUUID()).order();
        assertEquals(OrderStatus.PLACED, order.status());
        assertEquals(1, catalog.get(product.id()).availableQuantity());
        var placedEvent = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtDesc(
                order.id(), "order.placed").orElseThrow();

        publisher.publishPending();
        assertNotNull(outbox.findById(placedEvent.getId()).orElseThrow().getPublishedAt());

        worker.pollOnce();
        assertEquals(OrderStatus.CONFIRMED, orders.get(order.id()).status());
        assertEquals(1, catalog.get(product.id()).availableQuantity());
        long outboxRows = outbox.countByAggregateId(order.id());
        assertEquals(2, outboxRows);
        var statusChanged = outbox.findFirstByAggregateIdAndEventTypeOrderByCreatedAtDesc(
                order.id(), "order.status.changed").orElseThrow();
        assertTrue(statusChanged.getPayload().contains("\"status\":\"CONFIRMED\""));

        publisher.publishPending();
        assertNotNull(outbox.findById(statusChanged.getId()).orElseThrow().getPublishedAt());

        QueueEventMessage duplicate = new QueueEventMessage(placedEvent.getId(), placedEvent.getEventType(),
                placedEvent.getAggregateId(), placedEvent.getPayload());
        assertTrue(messenger.send("order-work", json.writeValueAsString(duplicate)));
        worker.pollOnce();

        assertEquals(OrderStatus.CONFIRMED, orders.get(order.id()).status());
        assertEquals(2, outbox.countByAggregateId(order.id()));
        assertEquals(1, catalog.get(product.id()).availableQuantity());
    }

    @Test
    void probeRoundTripRecordsReceiptAndIsIdempotent() {
        SqsProbeResponse sent = probes.sendSqsProbe(false);
        assertTrue(sent.sent());
        assertEquals(sent.id(), sent.correlationId());

        worker.pollOnce();
        SqsProbeResponse receipt = probes.lookup(sent.id());
        assertTrue(receipt.received());
        assertEquals("sqs.probe", receipt.messageType());
        assertNotNull(receipt.processedAt());

        String duplicate = json.writeValueAsString(Map.of(
                "probe", true, "correlationId", sent.id(), "fail", false));
        assertTrue(messenger.send("order-work", duplicate));
        worker.pollOnce();
        assertTrue(probes.lookup(sent.id()).received());
    }

    @Test
    void failedProbeMovesToDlqAndRedriveReturnsItToSource() {
        SqsProbeResponse sent = probes.sendSqsProbe(true);
        assertTrue(sent.sent());

        String dlqUrl = identifiers.queueUrl("order-work-dlq");
        for (int attempt = 0; attempt < 6 && approximateMessages(dlqUrl) == 0; attempt++) {
            worker.pollOnce();
        }
        assertTrue(approximateMessages(dlqUrl) > 0,
                "dlq=" + queueAttributes(dlqUrl) + " main=" + queueAttributes(identifiers.queueUrl("order-work")));
        assertFalse(probes.lookup(sent.id()).received());

        SqsRedriveResponse redrive = probes.redriveOrderWorkDlq();
        assertEquals("order-work-dlq", redrive.sourceQueue());
        assertEquals("order-work", redrive.destinationQueue());
        assertNotNull(redrive.taskHandle());

        String mainUrl = identifiers.queueUrl("order-work");
        List<Message> messages = receiveRedriven(mainUrl, sent.id());
        assertFalse(messages.isEmpty());
        for (Message message : messages) {
            assertTrue(message.body().contains(sent.id()));
            sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(mainUrl).receiptHandle(message.receiptHandle()).build());
        }
    }

    private Map<String, String> queueAttributes(String queueUrl) {
        return sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                        .queueUrl(queueUrl)
                        .attributeNamesWithStrings("All")
                        .build())
                .attributes()
                .entrySet()
                .stream()
                .collect(java.util.stream.Collectors.toMap(
                        entry -> entry.getKey().toString(), Map.Entry::getValue));
    }

    private long approximateMessages(String queueUrl) {
        String count = queueAttributes(queueUrl).get("ApproximateNumberOfMessages");
        return count == null ? 0 : Long.parseLong(count);
    }

    private List<Message> receiveRedriven(String queueUrl, String correlationId) {
        for (int attempt = 0; attempt < 6; attempt++) {
            var response = sqs.receiveMessage(ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(1)
                    .waitTimeSeconds(1)
                    .visibilityTimeout(0)
                    .build());
            if (response.hasMessages() && response.messages().stream()
                    .anyMatch(message -> message.body().contains(correlationId))) {
                return response.messages();
            }
        }
        return List.of();
    }
}
