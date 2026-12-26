package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.model.OutboxEventView;
import dev.we13ailab.flashsale.service.OutboxTransactionService;
import dev.we13ailab.flashsale.util.OrderEventPayload;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private final OutboxTransactionService outbox;
    private final MessagingProperties props;
    private final SqsMessenger sqs;
    private final SnsMessenger sns;
    private final OrderEventPayload payload;
    private final ObjectMapper json;
    private final Counter publishedCounter;
    private final Counter failedCounter;
    private final DemoActivityRecorder activity;
    private final AtomicBoolean running = new AtomicBoolean();

    public OutboxPublisher(OutboxTransactionService outbox, MessagingProperties props,
                           SqsMessenger sqs, SnsMessenger sns, OrderEventPayload payload,
                           ObjectMapper json, MeterRegistry meters,
                           DemoActivityRecorder activity) {
        this.outbox = outbox;
        this.props = props;
        this.sqs = sqs;
        this.sns = sns;
        this.payload = payload;
        this.json = json;
        this.activity = activity;
        this.publishedCounter = Counter.builder("flashsale.outbox.events")
                .tag("outcome", "published").register(meters);
        this.failedCounter = Counter.builder("flashsale.outbox.events")
                .tag("outcome", "failed").register(meters);
    }

    @Scheduled(fixedDelayString = "${app.messaging.outbox.poll-interval-ms:1000}")
    public void scheduledPublish() {
        if (!props.enabled() || !props.schedulingEnabled()) {
            return;
        }
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            publishPending();
        } catch (RuntimeException error) {
            log.atWarn().setCause(error).log("Outbox publish poll failed");
        } finally {
            running.set(false);
        }
    }

    public PublishSummary publishPending() {
        if (!props.enabled()) {
            return new PublishSummary(0, 0);
        }
        int published = 0;
        int failed = 0;
        for (OutboxEventView event : outbox.pending(props.outbox().batchSize())) {
            if (publish(event)) {
                outbox.markPublished(event.id(), Instant.now());
                publishedCounter.increment();
                published++;
            } else {
                failedCounter.increment();
                failed++;
                log.atWarn().addKeyValue("eventId", event.id())
                        .addKeyValue("eventType", event.eventType())
                        .log("Outbox event was not published; it will be retried");
            }
        }
        return new PublishSummary(published, failed);
    }

    private boolean publish(OutboxEventView event) {
        String status;
        try {
            status = payload.statusOf(event.payload());
        } catch (RuntimeException invalid) {
            log.atError().addKeyValue("eventId", event.id()).setCause(invalid)
                    .log("Outbox event has an invalid payload");
            activity.error("outbox", "publish event", "Outbox event has an invalid payload",
                    Map.of("eventId", event.id(), "eventType", event.eventType()));
            return false;
        }
        StatusEventMessage statusMessage = new StatusEventMessage(event.id(), "order.status.changed",
                event.aggregateId(), status, event.createdAt().toEpochMilli());
        String statusBody = json.writeValueAsString(statusMessage);
        boolean statusPublished = sns.publish(props.sns().orderEventsTopic(), statusBody);
        boolean workPublished = true;
        if (!"order.status.changed".equals(event.eventType())) {
            QueueEventMessage workMessage = new QueueEventMessage(event.id(), event.eventType(),
                    event.aggregateId(), event.payload());
            workPublished = sqs.send(props.sqs().orderWorkQueue(),
                    json.writeValueAsString(workMessage));
        }
        boolean published = statusPublished && workPublished;
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("eventId", event.id());
        details.put("eventType", event.eventType());
        details.put("orderId", event.aggregateId());
        details.put("status", status);
        details.put("sns", statusPublished);
        if (!"order.status.changed".equals(event.eventType())) {
            details.put("sqs", workPublished);
        }
        if (published) {
            activity.success("outbox", "publish event",
                    "Outbox event published from MySQL outbox", details);
        } else {
            activity.error("outbox", "publish event",
                    "Outbox event publish failed; transaction remains pending for retry", details);
        }
        return published;
    }

    public record PublishSummary(int published, int failed) {}
}
