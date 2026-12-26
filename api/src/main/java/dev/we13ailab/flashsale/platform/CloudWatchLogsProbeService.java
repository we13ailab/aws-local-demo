package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.Phase6Properties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.cloudwatchlogs.CloudWatchLogsClient;
import software.amazon.awssdk.services.cloudwatchlogs.model.CreateLogGroupRequest;
import software.amazon.awssdk.services.cloudwatchlogs.model.CreateLogStreamRequest;
import software.amazon.awssdk.services.cloudwatchlogs.model.InputLogEvent;
import software.amazon.awssdk.services.cloudwatchlogs.model.PutLogEventsRequest;
import software.amazon.awssdk.services.cloudwatchlogs.model.ResourceAlreadyExistsException;
import tools.jackson.databind.ObjectMapper;

@Service
public class CloudWatchLogsProbeService {
    private final CloudWatchLogsClient logs;
    private final Phase6Properties properties;
    private final AwsResilience resilience;
    private final ObjectMapper json;

    public CloudWatchLogsProbeService(CloudWatchLogsClient logs, Phase6Properties properties,
                                      AwsResilience resilience, ObjectMapper json) {
        this.logs = logs;
        this.properties = properties;
        this.resilience = resilience;
        this.json = json;
    }

    public ProbeResponse writeProbe() {
        String group = properties.cloudWatch().logGroup();
        String stream = properties.cloudWatch().logStream();
        ensureLogGroup(group);
        ensureLogStream(group, stream);
        String eventId = UUID.randomUUID().toString();
        Instant timestamp = Instant.now();
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("event", "flashsale.cloudwatch.probe");
        message.put("eventId", eventId);
        message.put("timestamp", timestamp.toString());
        String body = json.writeValueAsString(message);
        boolean written = resilience.execute("cloudwatchlogs", "write log probe", () -> {
            logs.putLogEvents(PutLogEventsRequest.builder()
                    .logGroupName(group)
                    .logStreamName(stream)
                    .logEvents(InputLogEvent.builder()
                            .message(body)
                            .timestamp(timestamp.toEpochMilli())
                            .build())
                    .build());
            return true;
        }, () -> false);
        if (!written) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "CloudWatch Logs is unavailable");
        }
        return new ProbeResponse(true, group, stream, eventId, timestamp);
    }

    private void ensureLogGroup(String group) {
        resilience.executeRequired("cloudwatchlogs", "ensure log group " + group, () -> {
            try {
                logs.createLogGroup(CreateLogGroupRequest.builder().logGroupName(group).build());
            } catch (ResourceAlreadyExistsException exists) {
                return true;
            }
            return true;
        });
    }

    private void ensureLogStream(String group, String stream) {
        resilience.executeRequired("cloudwatchlogs", "ensure log stream " + stream, () -> {
            try {
                logs.createLogStream(CreateLogStreamRequest.builder()
                        .logGroupName(group)
                        .logStreamName(stream)
                        .build());
            } catch (ResourceAlreadyExistsException exists) {
                return true;
            }
            return true;
        });
    }

    public record ProbeResponse(boolean ok, String logGroup, String logStream,
                                String eventId, Instant timestamp) {
    }
}
