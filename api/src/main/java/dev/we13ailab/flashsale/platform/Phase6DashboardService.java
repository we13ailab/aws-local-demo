package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.Phase6Properties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.messaging.AwsResourceIdentifiers;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.DescribeRuleRequest;
import software.amazon.awssdk.services.eventbridge.model.ListTargetsByRuleRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

@Service
public class Phase6DashboardService {
    private final Phase6Properties properties;
    private final CognitoService cognito;
    private final EventBridgeClient eventBridge;
    private final SqsClient sqs;
    private final AwsResourceIdentifiers identifiers;
    private final AwsResilience resilience;

    public Phase6DashboardService(Phase6Properties properties, CognitoService cognito,
                                  EventBridgeClient eventBridge, SqsClient sqs,
                                  AwsResourceIdentifiers identifiers, AwsResilience resilience) {
        this.properties = properties;
        this.cognito = cognito;
        this.eventBridge = eventBridge;
        this.sqs = sqs;
        this.identifiers = identifiers;
        this.resilience = resilience;
    }

    public Phase6Overview overview() {
        var expiry = properties.expiry();
        EventRule rule = null;
        if (expiry.enabled()) {
            rule = resilience.execute("eventbridge", "inspect reservation expiry rule", () -> {
                var description = eventBridge.describeRule(DescribeRuleRequest.builder()
                        .name(expiry.ruleName()).build());
                List<String> targets = eventBridge.listTargetsByRule(ListTargetsByRuleRequest.builder()
                                .rule(expiry.ruleName()).build()).targets().stream()
                        .map(target -> target.arn()).toList();
                return new EventRule(true, description.stateAsString(), description.scheduleExpression(), targets);
            }, () -> new EventRule(false, "unavailable", expiry.scheduleExpression(), List.of()));
        }
        CognitoIdentity identity = null;
        if (properties.cognito().enabled()) {
            var settings = cognito.identitySettings();
            identity = new CognitoIdentity(true, settings.userPoolId(), properties.cognito().userPoolName(),
                    settings.appClientId(), properties.cognito().appClientName(), settings.issuer());
        } else {
            identity = new CognitoIdentity(false, properties.cognito().userPoolId(),
                    properties.cognito().userPoolName(), properties.cognito().appClientId(),
                    properties.cognito().appClientName(), null);
        }
        return new Phase6Overview(properties.provisionResources(),
                new ExpiryInfo(expiry.enabled(), expiry.ruleName(), expiry.scheduleExpression(), expiry.queue(),
                        expiry.deadLetterQueue(), expiry.reservationTtl().toString(), rule),
                identity,
                new CloudWatchInfo(properties.cloudWatch().logGroup(), properties.cloudWatch().logStream()));
    }

    public ExpiryTrigger triggerExpiryScan() {
        var expiry = properties.expiry();
        if (!expiry.enabled()) {
            throw new ApiException(HttpStatus.CONFLICT, "Reservation expiry is disabled");
        }
        String messageId = resilience.executeRequired("sqs", "enqueue dashboard expiry tick", () ->
                sqs.sendMessage(SendMessageRequest.builder()
                        .queueUrl(identifiers.queueUrl(expiry.queue()))
                        .messageBody("{\"source\":\"dashboard\",\"type\":\"reservation-expiry-tick\"}")
                        .build()).messageId());
        return new ExpiryTrigger(true, expiry.queue(), messageId);
    }

    public record Phase6Overview(boolean provisionResources, ExpiryInfo expiry,
                                 CognitoIdentity cognito, CloudWatchInfo cloudWatch) {
    }

    public record ExpiryInfo(boolean enabled, String ruleName, String scheduleExpression,
                             String queue, String deadLetterQueue, String reservationTtl, EventRule rule) {
    }

    public record EventRule(boolean available, String state, String scheduleExpression, List<String> targets) {
    }

    public record CognitoIdentity(boolean enabled, String userPoolId, String userPoolName,
                                  String appClientId, String appClientName, String issuer) {
    }

    public record CloudWatchInfo(String logGroup, String logStream) {
    }

    public record ExpiryTrigger(boolean queued, String queue, String messageId) {
    }
}
