package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.AwsProperties;
import dev.we13ailab.flashsale.config.Phase6Properties;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutRuleRequest;
import software.amazon.awssdk.services.eventbridge.model.PutTargetsRequest;
import software.amazon.awssdk.services.eventbridge.model.RuleState;
import software.amazon.awssdk.services.eventbridge.model.Target;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.SqsException;

@Component
public class EventBridgeExpiryProvisioner {
    private final Phase6Properties properties;
    private final AwsProperties aws;
    private final EventBridgeClient events;
    private final SqsClient sqs;
    private final AwsResourceIdentifiers identifiers;
    private final AwsResilience resilience;

    public EventBridgeExpiryProvisioner(Phase6Properties properties, AwsProperties aws,
                                        EventBridgeClient events, SqsClient sqs,
                                        AwsResourceIdentifiers identifiers, AwsResilience resilience) {
        this.properties = properties;
        this.aws = aws;
        this.events = events;
        this.sqs = sqs;
        this.identifiers = identifiers;
        this.resilience = resilience;
    }

    @PostConstruct
    public void provisionOnStartup() {
        if (!properties.provisionResources() || !properties.expiry().enabled()) {
            return;
        }
        var expiry = properties.expiry();
        ensureQueue(expiry.deadLetterQueue(), null);
        ensureQueue(expiry.queue(), expiry.deadLetterQueue());
        String ruleArn = resilience.executeRequired("eventbridge", "create reservation expiry rule", () ->
                events.putRule(PutRuleRequest.builder()
                        .name(expiry.ruleName())
                        .description("Periodically expire stale PLACED reservations")
                        .scheduleExpression(expiry.scheduleExpression())
                        .state(RuleState.ENABLED)
                        .build()).ruleArn());
        String queueArn = identifiers.queueArn(expiry.queue());
        setQueuePolicy(expiry.queue(), queueArn, ruleArn);
        resilience.executeRequired("eventbridge", "target reservation expiry queue", () -> {
            events.putTargets(PutTargetsRequest.builder()
                    .rule(expiry.ruleName())
                    .targets(Target.builder().id("reservation-expiry-queue").arn(queueArn).build())
                    .build());
            return true;
        });
    }

    private void ensureQueue(String queueName, String deadLetterQueue) {
        String queueUrl = resilience.executeRequired("sqs", "ensure expiry queue " + queueName, () -> {
            try {
                return sqs.getQueueUrl(GetQueueUrlRequest.builder().queueName(queueName).build()).queueUrl();
            } catch (SqsException missing) {
                if (missing.statusCode() != 400 && missing.statusCode() != 404) {
                    throw missing;
                }
                return sqs.createQueue(CreateQueueRequest.builder().queueName(queueName).build()).queueUrl();
            }
        });
        identifiers.registerQueueUrl(queueName, queueUrl);
        Map<String, String> attributes = new HashMap<>();
        attributes.put("VisibilityTimeout", String.valueOf(Math.max(1,
                (properties.expiry().visibilityTimeoutMs() + 999) / 1000)));
        if (deadLetterQueue != null) {
            attributes.put("RedrivePolicy", "{\"deadLetterTargetArn\":\""
                    + identifiers.queueArn(deadLetterQueue) + "\",\"maxReceiveCount\":\"5\"}");
        }
        resilience.executeRequired("sqs", "configure expiry queue " + queueName, () -> {
            sqs.setQueueAttributes(builder -> builder.queueUrl(identifiers.queueUrl(queueName))
                    .attributesWithStrings(attributes));
            return true;
        });
    }

    private void setQueuePolicy(String queueName, String queueArn, String ruleArn) {
        String policy = "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Sid\":\"AllowEventBridgeExpiryRule\","
                + "\"Effect\":\"Allow\",\"Principal\":{\"Service\":\"events.amazonaws.com\"},"
                + "\"Action\":\"sqs:SendMessage\",\"Resource\":\"" + queueArn + "\","
                + "\"Condition\":{\"ArnEquals\":{\"aws:SourceArn\":\"" + ruleArn + "\"}}}]}";
        resilience.executeRequired("sqs", "authorize eventbridge for " + queueName, () -> {
            sqs.setQueueAttributes(builder -> builder
                    .queueUrl(identifiers.queueUrl(queueName))
                    .attributes(Map.of(QueueAttributeName.POLICY, policy)));
            return true;
        });
    }
}
