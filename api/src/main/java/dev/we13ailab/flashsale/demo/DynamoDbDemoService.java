package dev.we13ailab.flashsale.demo;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.TimelineEntry;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import dev.we13ailab.flashsale.storage.DynamoDbTimelineStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableResponse;
import software.amazon.awssdk.services.dynamodb.model.TableDescription;

@Service
public class DynamoDbDemoService {
    private final DynamoDbClient dynamo;
    private final DynamoDbTimelineStore store;
    private final MessagingProperties props;
    private final AwsResilience resilience;
    private final DemoActivityRecorder activity;

    public DynamoDbDemoService(DynamoDbClient dynamo, DynamoDbTimelineStore store,
                               MessagingProperties props, AwsResilience resilience,
                               DemoActivityRecorder activity) {
        this.dynamo = dynamo;
        this.store = store;
        this.props = props;
        this.resilience = resilience;
        this.activity = activity;
    }

    public DynamoDbOverview inspect() {
        String table = props.dynamodb().timelineTable();
        DescribeTableResponse response = resilience.execute("dynamodb", "describe " + table, () ->
                dynamo.describeTable(DescribeTableRequest.builder().tableName(table).build()),
                () -> null);
        String status = "UNKNOWN";
        Long itemCount = null;
        if (response != null && response.table() != null) {
            TableDescription description = response.table();
            status = description.tableStatusAsString();
            itemCount = description.itemCount();
        }
        List<TimelineEntry> recent = store.recent(50);
        return new DynamoDbOverview(table, status, itemCount, recent);
    }

    public List<TimelineEntry> timeline(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "orderId is required");
        }
        return store.list(orderId.trim());
    }

    public DemoActionResult writeProbe(String orderId) {
        long start = System.nanoTime();
        TimelineEntry entry = store.putProbe(orderId);
        long durationMs = elapsedMs(start);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("table", props.dynamodb().timelineTable());
        details.put("orderId", entry.orderId());
        details.put("eventKey", entry.eventKey());
        details.put("eventId", entry.eventId());
        activity.record("dynamodb", "put probe item", "ok",
                "Timeline probe item written to DynamoDB", details);
        return new DemoActionResult(true, "Timeline probe item stored",
                List.of(new DemoStep("PutItem " + props.dynamodb().timelineTable(), "ok",
                        "Stored eventKey " + entry.eventKey(), durationMs, entry)),
                entry);
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
    }

    public record DynamoDbOverview(String tableName, String tableStatus, Long itemCount,
                                   List<TimelineEntry> recentItems) {}
}
