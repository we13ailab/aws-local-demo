package dev.we13ailab.flashsale.storage;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.messaging.StatusEventMessage;
import dev.we13ailab.flashsale.model.TimelineEntry;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.dynamodb.model.ScanResponse;

@Component
public class DynamoDbTimelineStore {
    private final DynamoDbClient dynamo;
    private final MessagingProperties props;
    private final AwsResilience resilience;

    public DynamoDbTimelineStore(DynamoDbClient dynamo, MessagingProperties props,
                                 AwsResilience resilience) {
        this.dynamo = dynamo;
        this.props = props;
        this.resilience = resilience;
    }

    public void put(StatusEventMessage event) {
        String table = props.dynamodb().timelineTable();
        String eventKey = eventKey(event);
        boolean stored = resilience.execute("dynamodb", "put timeline " + table, () -> {
            Map<String, AttributeValue> item = Map.of(
                    "orderId", AttributeValue.fromS(event.orderId()),
                    "eventKey", AttributeValue.fromS(eventKey),
                    "eventId", AttributeValue.fromS(event.eventId()),
                    "eventType", AttributeValue.fromS(event.eventType()),
                    "status", AttributeValue.fromS(event.status()),
                    "occurredAt", AttributeValue.fromS(
                            Instant.ofEpochMilli(event.occurredAtMillis()).toString()));
            dynamo.putItem(PutItemRequest.builder().tableName(table).item(item).build());
            return true;
        }, () -> false);
        if (!stored) {
            throw new IllegalStateException("Timeline storage unavailable");
        }
    }

    public List<TimelineEntry> list(String orderId) {
        String table = props.dynamodb().timelineTable();
        List<TimelineEntry> entries = resilience.execute("dynamodb", "query timeline " + table, () -> {
            QueryResponse response = dynamo.query(QueryRequest.builder()
                    .tableName(table)
                    .keyConditionExpression("orderId = :orderId")
                    .expressionAttributeValues(Map.of(":orderId", AttributeValue.fromS(orderId)))
                    .scanIndexForward(true)
                    .build());
            return response.items().stream()
                    .map(this::toEntry)
                    .sorted(Comparator.comparing(TimelineEntry::eventKey))
                    .toList();
        }, () -> null);
        if (entries == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Timeline storage unavailable");
        }
        return entries;
    }

    public List<TimelineEntry> recent(int limit) {
        String table = props.dynamodb().timelineTable();
        List<TimelineEntry> entries = resilience.execute("dynamodb", "scan timeline " + table, () -> {
            ScanResponse response = dynamo.scan(ScanRequest.builder().tableName(table).build());
            return response.items().stream()
                    .map(this::toEntry)
                    .sorted(Comparator.comparing(TimelineEntry::eventKey).reversed())
                    .limit(Math.max(1, Math.min(limit, 100)))
                    .toList();
        }, () -> null);
        if (entries == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Timeline storage unavailable");
        }
        return entries;
    }

    public TimelineEntry putProbe(String requestedOrderId) {
        String orderId = requestedOrderId == null || requestedOrderId.isBlank()
                ? "timeline-probe-" + UUID.randomUUID().toString().substring(0, 8)
                : requestedOrderId.trim();
        long occurredAt = System.currentTimeMillis();
        String eventId = UUID.randomUUID().toString();
        StatusEventMessage event = new StatusEventMessage(eventId, "demo.timeline.probe",
                orderId, "PROBE", occurredAt);
        put(event);
        return new TimelineEntry(eventId, orderId, event.eventType(), event.status(),
                eventKey(event), Instant.ofEpochMilli(occurredAt));
    }

    private TimelineEntry toEntry(Map<String, AttributeValue> item) {
        String occurredAt = text(item, "occurredAt");
        return new TimelineEntry(
                text(item, "eventId"),
                text(item, "orderId"),
                text(item, "eventType"),
                text(item, "status"),
                text(item, "eventKey"),
                occurredAt == null ? null : Instant.parse(occurredAt));
    }

    private static String text(Map<String, AttributeValue> item, String key) {
        AttributeValue value = item.get(key);
        return value == null ? null : value.s();
    }

    private static String eventKey(StatusEventMessage event) {
        return String.format(Locale.ROOT, "%013d#%s", event.occurredAtMillis(), event.eventId());
    }
}
