package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.PublishRequest;

@Component
public class SnsMessenger {
    private final SnsClient sns;
    private final AwsResourceIdentifiers identifiers;
    private final AwsResilience resilience;
    private final DemoActivityRecorder activity;

    public SnsMessenger(SnsClient sns, AwsResourceIdentifiers identifiers,
                        AwsResilience resilience, DemoActivityRecorder activity) {
        this.sns = sns;
        this.identifiers = identifiers;
        this.resilience = resilience;
        this.activity = activity;
    }

    public boolean publish(String topicName, String message) {
        boolean published = resilience.execute("sns", "publish " + topicName, () -> {
            String topicArn = identifiers.topicArn(topicName);
            sns.publish(PublishRequest.builder()
                    .topicArn(topicArn)
                    .message(message)
                    .build());
            return true;
        }, () -> false);
        if (published) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("topic", topicName);
            details.put("message", message);
            activity.success("sns", "publish message", "Event accepted by SNS", details);
        }
        return published;
    }
}
