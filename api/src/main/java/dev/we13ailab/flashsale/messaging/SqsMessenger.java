package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

@Component
public class SqsMessenger {
    private final SqsClient sqs;
    private final AwsResourceIdentifiers identifiers;
    private final AwsResilience resilience;
    private final DemoActivityRecorder activity;

    public SqsMessenger(SqsClient sqs, AwsResourceIdentifiers identifiers,
                        AwsResilience resilience, DemoActivityRecorder activity) {
        this.sqs = sqs;
        this.identifiers = identifiers;
        this.resilience = resilience;
        this.activity = activity;
    }

    public boolean send(String queueName, String body) {
        boolean sent = resilience.execute("sqs", "send " + queueName, () -> {
            String queueUrl = identifiers.queueUrl(queueName);
            sqs.sendMessage(SendMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .messageBody(body)
                    .build());
            return true;
        }, () -> false);
        if (sent) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("queue", queueName);
            details.put("body", body);
            activity.success("sqs", "send message", "Message accepted by SQS", details);
        }
        return sent;
    }
}
