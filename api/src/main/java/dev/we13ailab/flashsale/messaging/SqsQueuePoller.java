package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.List;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

@Component
public class SqsQueuePoller {
    private final SqsClient sqs;
    private final AwsResourceIdentifiers identifiers;
    private final AwsResilience resilience;

    public SqsQueuePoller(SqsClient sqs, AwsResourceIdentifiers identifiers, AwsResilience resilience) {
        this.sqs = sqs;
        this.identifiers = identifiers;
        this.resilience = resilience;
    }

    public List<ReceivedMessage> receive(String queueName, int maxMessages,
                                         long waitTimeMs, long visibilityTimeoutMs) {
        ReceiveMessageResponse response = resilience.execute("sqs", "receive " + queueName,
                () -> sqs.receiveMessage(ReceiveMessageRequest.builder()
                        .queueUrl(identifiers.queueUrl(queueName))
                        .maxNumberOfMessages(maxMessages)
                        .waitTimeSeconds(waitSeconds(waitTimeMs))
                        .visibilityTimeout(visibilitySeconds(visibilityTimeoutMs))
                        .build()),
                () -> null);
        if (response == null || !response.hasMessages()) {
            return List.of();
        }
        return response.messages().stream()
                .map(message -> new ReceivedMessage(message.messageId(), message.receiptHandle(),
                        message.body()))
                .toList();
    }

    public void delete(String queueName, String receiptHandle) {
        resilience.execute("sqs", "delete " + queueName, () -> {
            sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(identifiers.queueUrl(queueName))
                    .receiptHandle(receiptHandle)
                    .build());
            return true;
        }, () -> false);
    }

    public void retry(String queueName, String receiptHandle, long retryDelayMs) {
        int delaySeconds = (int) Math.max(0, retryDelayMs / 1000);
        resilience.execute("sqs", "retry " + queueName, () -> {
            sqs.changeMessageVisibility(ChangeMessageVisibilityRequest.builder()
                    .queueUrl(identifiers.queueUrl(queueName))
                    .receiptHandle(receiptHandle)
                    .visibilityTimeout(delaySeconds)
                    .build());
            return true;
        }, () -> false);
    }

    private static int waitSeconds(long millis) {
        return (int) Math.max(0, Math.min(20, millis / 1000));
    }

    private static int visibilitySeconds(long millis) {
        return (int) Math.max(1, Math.min(43200, (millis + 999) / 1000));
    }

    public record ReceivedMessage(String messageId, String receiptHandle, String body) {}
}
