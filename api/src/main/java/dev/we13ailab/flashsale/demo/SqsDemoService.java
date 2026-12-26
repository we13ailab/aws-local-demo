package dev.we13ailab.flashsale.demo;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.messaging.AwsResourceIdentifiers;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesResponse;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class SqsDemoService {
    private final SqsClient sqs;
    private final AwsResourceIdentifiers identifiers;
    private final MessagingProperties props;
    private final AwsResilience resilience;
    private final ObjectMapper json;

    public SqsDemoService(SqsClient sqs, AwsResourceIdentifiers identifiers,
                          MessagingProperties props, AwsResilience resilience, ObjectMapper json) {
        this.sqs = sqs;
        this.identifiers = identifiers;
        this.props = props;
        this.resilience = resilience;
        this.json = json;
    }

    public SqsOverview inspect() {
        MessagingProperties.Sqs sqsProps = props.sqs();
        MessagingProperties.Sns snsProps = props.sns();
        List<QueueSnapshot> queues = new ArrayList<>();
        queues.add(snapshot(sqsProps.orderWorkQueue(), "Order work queue"));
        queues.add(snapshot(sqsProps.orderWorkDlq(), "Order work DLQ"));
        queues.add(snapshot(snsProps.timelineQueue(), "Timeline fanout queue"));
        queues.add(snapshot(snsProps.timelineDlq(), "Timeline DLQ"));
        queues.add(snapshot(snsProps.notificationQueue(), "Notification fanout queue"));
        queues.add(snapshot(snsProps.notificationDlq(), "Notification DLQ"));
        return new SqsOverview(queues);
    }

    private QueueSnapshot snapshot(String name, String role) {
        String url = identifiers.queueUrl(name);
        GetQueueAttributesResponse response = resilience.execute("sqs", "inspect " + name, () ->
                sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                        .queueUrl(url)
                        .attributeNames(QueueAttributeName.ALL)
                        .build()), () -> null);
        if (response == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SQS unavailable");
        }
        Map<QueueAttributeName, String> attrs = response.attributes();
        String redrivePolicy = attr(attrs, QueueAttributeName.REDRIVE_POLICY);
        String deadLetterTarget = null;
        Integer maxReceiveCount = null;
        if (redrivePolicy != null && !redrivePolicy.isBlank()) {
            try {
                JsonNode node = json.readTree(redrivePolicy);
                String targetArn = node.has("deadLetterTargetArn")
                        ? node.get("deadLetterTargetArn").asString() : null;
                deadLetterTarget = queueNameFromArn(targetArn);
                if (node.has("maxReceiveCount")) {
                    maxReceiveCount = Integer.parseInt(node.get("maxReceiveCount").asString());
                }
            } catch (RuntimeException ignored) {
                // Keep raw policy visible even if a non-standard implementation returns unexpected JSON.
            }
        }
        return new QueueSnapshot(
                name,
                role,
                url,
                identifiers.queueArn(name),
                parseLong(attr(attrs, QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES)),
                parseLong(attr(attrs, QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE)),
                parseLong(attr(attrs, QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_DELAYED)),
                parseInt(attr(attrs, QueueAttributeName.VISIBILITY_TIMEOUT), 30),
                redrivePolicy,
                deadLetterTarget,
                maxReceiveCount,
                attr(attrs, QueueAttributeName.POLICY));
    }

    private static String attr(Map<QueueAttributeName, String> attrs, QueueAttributeName key) {
        String value = attrs.get(key);
        return value == null || value.isBlank() ? null : value;
    }

    private static String queueNameFromArn(String arn) {
        if (arn == null || arn.isBlank()) {
            return null;
        }
        int index = arn.lastIndexOf(':');
        return index >= 0 && index + 1 < arn.length() ? arn.substring(index + 1) : arn;
    }

    private static long parseLong(String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException error) {
            return 0;
        }
    }

    private static int parseInt(String value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    public record SqsOverview(List<QueueSnapshot> queues) {}

    public record QueueSnapshot(String name, String role, String url, String arn,
                                long visibleMessages, long inFlightMessages, long delayedMessages,
                                int visibilityTimeoutSeconds, String redrivePolicy,
                                String deadLetterTarget, Integer maxReceiveCount, String policy) {}
}
