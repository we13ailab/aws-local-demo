package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.service.WorkerTransactionService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

@Component
public class OrderWorkConsumer {
    private static final Logger log = LoggerFactory.getLogger(OrderWorkConsumer.class);
    private final SqsClient sqs;
    private final MessagingProperties props;
    private final AwsResourceIdentifiers identifiers;
    private final dev.we13ailab.flashsale.resilience.AwsResilience resilience;
    private final WorkerTransactionService transactions;
    private final ObjectMapper json;
    private final DemoActivityRecorder activity;
    private final Counter processedCounter;
    private final Counter duplicateCounter;
    private final Counter failedCounter;
    private final AtomicBoolean running = new AtomicBoolean();

    public OrderWorkConsumer(SqsClient sqs, MessagingProperties props,
                             AwsResourceIdentifiers identifiers,
                             dev.we13ailab.flashsale.resilience.AwsResilience resilience,
                             WorkerTransactionService transactions, ObjectMapper json,
                             MeterRegistry meters, DemoActivityRecorder activity) {
        this.sqs = sqs;
        this.props = props;
        this.identifiers = identifiers;
        this.resilience = resilience;
        this.transactions = transactions;
        this.json = json;
        this.activity = activity;
        this.processedCounter = Counter.builder("flashsale.worker.messages")
                .tag("queue", props.sqs().orderWorkQueue()).tag("outcome", "processed").register(meters);
        this.duplicateCounter = Counter.builder("flashsale.worker.messages")
                .tag("queue", props.sqs().orderWorkQueue()).tag("outcome", "duplicate").register(meters);
        this.failedCounter = Counter.builder("flashsale.worker.messages")
                .tag("queue", props.sqs().orderWorkQueue()).tag("outcome", "failed").register(meters);
    }

    @Scheduled(fixedDelayString = "${app.messaging.sqs.poll-interval-ms:1000}")
    public void scheduledPoll() {
        if (!props.enabled() || !props.schedulingEnabled()) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            pollOnce();
        } catch (RuntimeException error) {
            log.atWarn().setCause(error).log("Order worker poll failed");
        } finally {
            running.set(false);
        }
    }

    public void pollOnce() {
        if (!props.enabled()) {
            return;
        }
        MessagingProperties.Sqs sqsProps = props.sqs();
        String queueUrl = identifiers.queueUrl(sqsProps.orderWorkQueue());
        ReceiveMessageResponse response = resilience.execute("sqs", "receive " + sqsProps.orderWorkQueue(),
                () -> sqs.receiveMessage(ReceiveMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .maxNumberOfMessages(sqsProps.maxMessages())
                        .waitTimeSeconds(waitSeconds(sqsProps.waitTimeMs()))
                        .visibilityTimeout(visibilitySeconds(sqsProps.visibilityTimeoutMs()))
                        .build()),
                () -> null);
        if (response == null || !response.hasMessages()) {
            return;
        }
        List<Message> messages = response.messages();
        for (Message message : messages) {
            handle(queueUrl, message, sqsProps);
        }
    }

    private void handle(String queueUrl, Message message, MessagingProperties.Sqs sqsProps) {
        try {
            JsonNode node = json.readTree(message.body());
            JsonNode probe = node.get("probe");
            if (probe != null && probe.asBoolean(false)) {
                JsonNode fail = node.get("fail");
                if (fail != null && fail.asBoolean(false)) {
                    throw new IllegalStateException("Simulated SQS probe failure");
                }
                String correlationId = requiredText(node, "correlationId");
                boolean newlyProcessed;
                try {
                    newlyProcessed = transactions.recordProbe(correlationId);
                } catch (DataIntegrityViolationException duplicate) {
                    newlyProcessed = false;
                }
                count(newlyProcessed);
                if (newlyProcessed) {
                    activity.success("sqs", "process probe",
                            "Probe message received and recorded as an idempotent receipt",
                            Map.of("correlationId", correlationId,
                                    "queue", sqsProps.orderWorkQueue()));
                } else {
                    activity.record("sqs", "process probe", "info",
                            "Duplicate probe ignored using worker receipt",
                            Map.of("correlationId", correlationId));
                }
            } else {
                QueueEventMessage event = new QueueEventMessage(
                        requiredText(node, "eventId"),
                        requiredText(node, "eventType"),
                        requiredText(node, "aggregateId"),
                        requiredText(node, "payload"));
                boolean newlyProcessed;
                try {
                    newlyProcessed = transactions.processOrderEvent(event);
                } catch (DataIntegrityViolationException duplicate) {
                    newlyProcessed = false;
                }
                count(newlyProcessed);
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("eventId", event.eventId());
                details.put("eventType", event.eventType());
                details.put("orderId", event.aggregateId());
                if (newlyProcessed) {
                    activity.success("sqs", "process order message",
                            "Order work message processed inside a MySQL transaction", details);
                } else {
                    activity.record("sqs", "process order message", "info",
                            "Duplicate order work message ignored using receipt", details);
                }
            }
            delete(queueUrl, message);
        } catch (RuntimeException error) {
            failedCounter.increment();
            log.atWarn().addKeyValue("messageId", message.messageId())
                    .addKeyValue("queue", sqsProps.orderWorkQueue())
                    .setCause(error).log("Order work message failed; leaving it for retry or DLQ");
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("messageId", message.messageId());
            details.put("queue", sqsProps.orderWorkQueue());
            details.put("reason", error.getMessage());
            activity.error("sqs", "message failed",
                    "Order work message failed; visibility timeout set for retry or DLQ", details);
            retry(queueUrl, message, sqsProps.retryDelayMs());
        }
    }

    private void count(boolean newlyProcessed) {
        if (newlyProcessed) {
            processedCounter.increment();
        } else {
            duplicateCounter.increment();
        }
    }

    private void delete(String queueUrl, Message message) {
        boolean deleted = resilience.execute("sqs", "delete " + message.messageId(), () -> {
            sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(message.receiptHandle())
                    .build());
            return true;
        }, () -> false);
        if (!deleted) {
            log.atWarn().addKeyValue("messageId", message.messageId())
                    .log("Processed message could not be deleted; duplicate delivery will be ignored");
        }
    }

    private void retry(String queueUrl, Message message, long retryDelayMs) {
        int delaySeconds = (int) Math.max(0, retryDelayMs / 1000);
        resilience.execute("sqs", "retry " + message.messageId(), () -> {
            sqs.changeMessageVisibility(ChangeMessageVisibilityRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(message.receiptHandle())
                    .visibilityTimeout(delaySeconds)
                    .build());
            return true;
        }, () -> false);
    }

    private static String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.asString().isBlank()) {
            throw new IllegalArgumentException("Missing SQS message field: " + field);
        }
        return value.asString();
    }

    private static int waitSeconds(long millis) {
        return (int) Math.max(0, Math.min(20, millis / 1000));
    }

    private static int visibilitySeconds(long millis) {
        return (int) Math.max(1, Math.min(43200, (millis + 999) / 1000));
    }
}
