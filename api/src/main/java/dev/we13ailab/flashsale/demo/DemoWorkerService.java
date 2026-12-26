package dev.we13ailab.flashsale.demo;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.messaging.NotificationWorkConsumer;
import dev.we13ailab.flashsale.messaging.OrderWorkConsumer;
import dev.we13ailab.flashsale.messaging.OutboxPublisher;
import dev.we13ailab.flashsale.messaging.TimelineWorkConsumer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class DemoWorkerService {
    private final MessagingProperties props;
    private final OutboxPublisher publisher;
    private final OrderWorkConsumer orderWork;
    private final TimelineWorkConsumer timelineWork;
    private final NotificationWorkConsumer notificationWork;
    private final DemoActivityRecorder activity;

    public DemoWorkerService(MessagingProperties props, OutboxPublisher publisher,
                             OrderWorkConsumer orderWork, TimelineWorkConsumer timelineWork,
                             NotificationWorkConsumer notificationWork,
                             DemoActivityRecorder activity) {
        this.props = props;
        this.publisher = publisher;
        this.orderWork = orderWork;
        this.timelineWork = timelineWork;
        this.notificationWork = notificationWork;
        this.activity = activity;
    }

    public DemoActionResult publishOutbox() {
        requireEnabled();
        long start = System.nanoTime();
        OutboxPublisher.PublishSummary summary = publisher.publishPending();
        long durationMs = elapsedMs(start);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("published", summary.published());
        data.put("failed", summary.failed());
        activity.record("outbox", "manual publish", summary.failed() == 0 ? "ok" : "info",
                "Manual outbox poll completed",
                Map.of("published", summary.published(), "failed", summary.failed()));
        return new DemoActionResult(summary.failed() == 0,
                "Outbox poll published " + summary.published() + " event(s), "
                        + summary.failed() + " failed",
                List.of(new DemoStep("Publish pending MySQL outbox events",
                        summary.failed() == 0 ? "ok" : "error",
                        "Batch size " + props.outbox().batchSize(), durationMs, data)),
                data);
    }

    public DemoActionResult pollOrderWork() {
        return poll("Order worker", "order.worker.poll", props.sqs().orderWorkQueue(),
                orderWork::pollOnce);
    }

    public DemoActionResult pollTimelineWork() {
        return poll("Timeline worker", "timeline.worker.poll", props.sns().timelineQueue(),
                timelineWork::pollOnce);
    }

    public DemoActionResult pollNotificationWork() {
        return poll("Notification worker", "notification.worker.poll",
                props.sns().notificationQueue(), notificationWork::pollOnce);
    }

    private DemoActionResult poll(String label, String action, String queue, Runnable poll) {
        requireEnabled();
        long start = System.nanoTime();
        poll.run();
        long durationMs = elapsedMs(start);
        Map<String, Object> data = Map.of("queue", queue);
        activity.record("worker", action, "info", "Manual " + label + " poll completed",
                Map.of("queue", queue));
        return new DemoActionResult(true, label + " polled " + queue,
                List.of(new DemoStep(label + " pollOnce", "ok",
                        "Received and processed available messages from " + queue,
                        durationMs, data)),
                data);
    }

    private void requireEnabled() {
        if (!props.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Messaging is disabled");
        }
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
    }
}
