package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.repository.WorkerReceiptRepository;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import software.amazon.awssdk.services.sqs.SqsClient;

@Service
public class SqsProbeService {
    private final MessagingProperties props;
    private final SqsMessenger messenger;
    private final SqsClient sqs;
    private final AwsResourceIdentifiers identifiers;
    private final AwsResilience resilience;
    private final WorkerReceiptRepository receipts;
    private final ObjectMapper json;
    private final DemoActivityRecorder activity;

    public SqsProbeService(MessagingProperties props, SqsMessenger messenger, SqsClient sqs,
                           AwsResourceIdentifiers identifiers, AwsResilience resilience,
                           WorkerReceiptRepository receipts, ObjectMapper json,
                           DemoActivityRecorder activity) {
        this.props = props;
        this.messenger = messenger;
        this.sqs = sqs;
        this.identifiers = identifiers;
        this.resilience = resilience;
        this.receipts = receipts;
        this.json = json;
        this.activity = activity;
    }

    public SqsProbeResponse sendSqsProbe(boolean fail) {
        if (!props.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Messaging is disabled");
        }
        String correlationId = UUID.randomUUID().toString();
        ProbeMessage message = new ProbeMessage(true, correlationId, fail);
        boolean sent = messenger.send(props.sqs().orderWorkQueue(), json.writeValueAsString(message));
        if (!sent) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SQS unavailable");
        }
        activity.record("sqs", "probe", "info",
                fail ? "Failing probe sent to trigger retry and DLQ"
                        : "Probe message sent to order-work",
                Map.of("correlationId", correlationId, "queue", props.sqs().orderWorkQueue(),
                        "fail", fail));
        return new SqsProbeResponse(correlationId, correlationId, props.sqs().orderWorkQueue(),
                true, false, null, null);
    }

    public SqsProbeResponse lookup(String correlationId) {
        return receipts.findByMessageKey(correlationId)
                .map(receipt -> new SqsProbeResponse(correlationId, correlationId,
                        props.sqs().orderWorkQueue(), false, true,
                        receipt.getMessageType(), receipt.getProcessedAt()))
                .orElseGet(() -> new SqsProbeResponse(correlationId, correlationId,
                        props.sqs().orderWorkQueue(), false, false, null, null));
    }

    public SqsRedriveResponse redriveOrderWorkDlq() {
        if (!props.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Messaging is disabled");
        }
        String sourceQueue = props.sqs().orderWorkDlq();
        String destinationQueue = props.sqs().orderWorkQueue();
        String sourceArn = identifiers.queueArn(sourceQueue);
        String taskHandle = resilience.execute("sqs", "redrive " + sourceQueue, () ->
                sqs.startMessageMoveTask(builder -> builder.sourceArn(sourceArn)).taskHandle(),
                () -> null);
        if (taskHandle == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SQS redrive unavailable");
        }
        activity.record("sqs", "redrive DLQ", "info",
                "Started moving messages from dead-letter queue back to source queue",
                Map.of("sourceQueue", sourceQueue, "destinationQueue", destinationQueue,
                        "taskHandle", taskHandle));
        return new SqsRedriveResponse(sourceQueue, destinationQueue, taskHandle);
    }
}
