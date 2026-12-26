package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.repository.WorkerReceiptRepository;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
public class SnsProbeService {
    private final MessagingProperties props;
    private final SnsMessenger messenger;
    private final WorkerReceiptRepository receipts;
    private final ObjectMapper json;
    private final DemoActivityRecorder activity;
    private final ConcurrentHashMap<String, String> probeOrders = new ConcurrentHashMap<>();

    public SnsProbeService(MessagingProperties props, SnsMessenger messenger,
                           WorkerReceiptRepository receipts, ObjectMapper json,
                           DemoActivityRecorder activity) {
        this.props = props;
        this.messenger = messenger;
        this.receipts = receipts;
        this.json = json;
        this.activity = activity;
    }

    public SnsProbeResponse publishProbe(String requestedOrderId) {
        if (!props.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Messaging is disabled");
        }
        String eventId = UUID.randomUUID().toString();
        String orderId = requestedOrderId != null && !requestedOrderId.isBlank()
                ? requestedOrderId.trim()
                : "sns-probe-" + eventId.substring(0, 8);
        StatusEventMessage event = new StatusEventMessage(eventId, "order.status.changed",
                orderId, "PROBE", Instant.now().toEpochMilli());
        String message = json.writeValueAsString(event);
        String topic = props.sns().orderEventsTopic();
        if (!messenger.publish(topic, message)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SNS unavailable");
        }
        probeOrders.put(eventId, orderId);
        activity.record("sns", "probe", "info",
                "SNS probe event published; fanout will target timeline and notification workers",
                Map.of("eventId", eventId, "topic", topic, "orderId", orderId));
        return response(eventId, orderId, true);
    }

    public SnsProbeResponse lookup(String eventId) {
        String orderId = resolveOrderId(eventId);
        boolean published = probeOrders.containsKey(eventId)
                || receipts.existsByMessageKey("timeline:" + eventId)
                || receipts.existsByMessageKey("email:" + eventId);
        return response(eventId, orderId, published);
    }

    private SnsProbeResponse response(String eventId, String orderId, boolean published) {
        return new SnsProbeResponse(
                eventId,
                eventId,
                props.sns().orderEventsTopic(),
                orderId,
                "PROBE",
                published,
                receipts.existsByMessageKey("timeline:" + eventId),
                receipts.existsByMessageKey("email:" + eventId));
    }

    private String resolveOrderId(String eventId) {
        String known = probeOrders.get(eventId);
        if (known != null) {
            return known;
        }
        return receipts.findByMessageKey("timeline:" + eventId)
                .or(() -> receipts.findByMessageKey("email:" + eventId))
                .map(receipt -> receipt.getOrderId())
                .orElse(null);
    }
}
