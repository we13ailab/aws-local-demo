package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.config.Phase6Properties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.service.OrderTransactionService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.phase6.expiry", name = "enabled", havingValue = "true")
public class ReservationExpiryConsumer {
    private static final Logger log = LoggerFactory.getLogger(ReservationExpiryConsumer.class);
    private final Phase6Properties properties;
    private final MessagingProperties messaging;
    private final SqsQueuePoller poller;
    private final OrderTransactionService transactions;
    private final DemoActivityRecorder activity;
    private final Counter expiredCounter;
    private final AtomicBoolean running = new AtomicBoolean();

    public ReservationExpiryConsumer(Phase6Properties properties, MessagingProperties messaging,
                                     SqsQueuePoller poller, OrderTransactionService transactions,
                                     DemoActivityRecorder activity, MeterRegistry meters) {
        this.properties = properties;
        this.messaging = messaging;
        this.poller = poller;
        this.transactions = transactions;
        this.activity = activity;
        this.expiredCounter = Counter.builder("flashsale.reservations.expired").register(meters);
    }

    @Scheduled(fixedDelayString = "${app.phase6.expiry.poll-interval-ms:1000}")
    public void scheduledPoll() {
        if (!messaging.enabled() || !messaging.schedulingEnabled()
                || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            pollOnce();
        } catch (RuntimeException error) {
            log.atWarn().setCause(error).log("Reservation expiry poll failed");
        } finally {
            running.set(false);
        }
    }

    public int pollOnce() {
        var expiry = properties.expiry();
        var messages = poller.receive(expiry.queue(), 5, messaging.sqs().waitTimeMs(),
                expiry.visibilityTimeoutMs());
        int expired = 0;
        for (var message : messages) {
            try {
                int count = transactions.expireDueReservations();
                expired += count;
                expiredCounter.increment(count);
                activity.success("eventbridge", "expire reservations",
                        "Scheduled expiry trigger processed due reservations",
                        Map.of("messageId", message.messageId(), "expiredCount", count));
                poller.delete(expiry.queue(), message.receiptHandle());
            } catch (RuntimeException error) {
                log.atWarn().addKeyValue("messageId", message.messageId()).setCause(error)
                        .log("Reservation expiry failed; leaving trigger for retry");
                activity.error("eventbridge", "expire reservations",
                        "Scheduled expiry trigger failed; leaving it for retry",
                        Map.of("messageId", message.messageId(), "reason", String.valueOf(error.getMessage())));
                poller.retry(expiry.queue(), message.receiptHandle(), expiry.retryDelayMs());
            }
        }
        return expired;
    }
}
