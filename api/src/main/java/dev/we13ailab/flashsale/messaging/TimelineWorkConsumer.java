package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.service.TimelineProjectionService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class TimelineWorkConsumer {
    private static final Logger log = LoggerFactory.getLogger(TimelineWorkConsumer.class);
    private final SqsQueuePoller poller;
    private final StatusEventParser parser;
    private final TimelineProjectionService projections;
    private final MessagingProperties props;
    private final DemoActivityRecorder activity;
    private final Counter processedCounter;
    private final Counter duplicateCounter;
    private final Counter failedCounter;
    private final AtomicBoolean running = new AtomicBoolean();

    public TimelineWorkConsumer(SqsQueuePoller poller, StatusEventParser parser,
                                TimelineProjectionService projections, MessagingProperties props,
                                MeterRegistry meters, DemoActivityRecorder activity) {
        this.poller = poller;
        this.parser = parser;
        this.projections = projections;
        this.props = props;
        this.activity = activity;
        this.processedCounter = Counter.builder("flashsale.worker.messages")
                .tag("queue", props.sns().timelineQueue()).tag("outcome", "processed").register(meters);
        this.duplicateCounter = Counter.builder("flashsale.worker.messages")
                .tag("queue", props.sns().timelineQueue()).tag("outcome", "duplicate").register(meters);
        this.failedCounter = Counter.builder("flashsale.worker.messages")
                .tag("queue", props.sns().timelineQueue()).tag("outcome", "failed").register(meters);
    }

    @Scheduled(fixedDelayString = "${app.messaging.sns.poll-interval-ms:1000}")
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
            log.atWarn().setCause(error).log("Timeline worker poll failed");
        } finally {
            running.set(false);
        }
    }

    public void pollOnce() {
        if (!props.enabled()) {
            return;
        }
        MessagingProperties.Sns sns = props.sns();
        String queue = sns.timelineQueue();
        for (SqsQueuePoller.ReceivedMessage message : poller.receive(queue, sns.maxMessages(),
                sns.waitTimeMs(), sns.visibilityTimeoutMs())) {
            try {
                StatusEventMessage event = parser.parse(message.body());
                boolean newlyProcessed;
                try {
                    newlyProcessed = projections.project(event);
                } catch (DataIntegrityViolationException duplicate) {
                    newlyProcessed = false;
                }
                if (newlyProcessed) {
                    processedCounter.increment();
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("eventId", event.eventId());
                    details.put("orderId", event.orderId());
                    details.put("status", event.status());
                    details.put("queue", queue);
                    activity.success("dynamodb", "project timeline event",
                            "SNS fanout message projected into the DynamoDB timeline", details);
                } else {
                    duplicateCounter.increment();
                    activity.record("dynamodb", "project timeline event", "info",
                            "Duplicate timeline event ignored using worker receipt",
                            Map.of("eventId", event.eventId(), "orderId", event.orderId()));
                }
                poller.delete(queue, message.receiptHandle());
            } catch (RuntimeException error) {
                failedCounter.increment();
                log.atWarn().addKeyValue("messageId", message.messageId()).addKeyValue("queue", queue)
                        .setCause(error).log("Timeline work message failed; leaving it for retry or DLQ");
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("messageId", message.messageId());
                details.put("queue", queue);
                details.put("reason", error.getMessage());
                activity.error("dynamodb", "timeline message failed",
                        "Timeline projection failed; leaving SQS message for retry or DLQ", details);
                poller.retry(queue, message.receiptHandle(), sns.retryDelayMs());
            }
        }
    }
}
