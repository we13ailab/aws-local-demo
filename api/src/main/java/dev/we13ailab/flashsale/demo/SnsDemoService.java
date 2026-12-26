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
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.GetSubscriptionAttributesRequest;
import software.amazon.awssdk.services.sns.model.ListSubscriptionsByTopicRequest;
import software.amazon.awssdk.services.sns.model.ListSubscriptionsByTopicResponse;
import software.amazon.awssdk.services.sns.model.Subscription;

@Service
public class SnsDemoService {
    private final SnsClient sns;
    private final AwsResourceIdentifiers identifiers;
    private final MessagingProperties props;
    private final AwsResilience resilience;

    public SnsDemoService(SnsClient sns, AwsResourceIdentifiers identifiers,
                          MessagingProperties props, AwsResilience resilience) {
        this.sns = sns;
        this.identifiers = identifiers;
        this.props = props;
        this.resilience = resilience;
    }

    public SnsOverview inspect() {
        String topicName = props.sns().orderEventsTopic();
        String topicArn = identifiers.topicArn(topicName);
        List<SubscriptionSnapshot> subscriptions = new ArrayList<>();
        String nextToken = null;
        do {
            String token = nextToken;
            ListSubscriptionsByTopicResponse response = resilience.execute("sns",
                    "list subscriptions " + topicName, () ->
                            sns.listSubscriptionsByTopic(ListSubscriptionsByTopicRequest.builder()
                                    .topicArn(topicArn)
                                    .nextToken(token)
                                    .build()), () -> null);
            if (response == null) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SNS unavailable");
            }
            for (Subscription subscription : response.subscriptions()) {
                String rawDelivery = subscriptionAttribute(subscription.subscriptionArn(),
                        "RawMessageDelivery");
                subscriptions.add(new SubscriptionSnapshot(
                        subscription.subscriptionArn(),
                        subscription.protocol(),
                        subscription.endpoint(),
                        rawDelivery == null ? "false" : rawDelivery,
                        subscription.subscriptionArn() == null
                                || subscription.subscriptionArn().equals("PendingConfirmation")));
            }
            nextToken = response.nextToken();
        } while (nextToken != null && !nextToken.isBlank());
        return new SnsOverview(topicName, topicArn, subscriptions);
    }

    private String subscriptionAttribute(String subscriptionArn, String attribute) {
        if (subscriptionArn == null || subscriptionArn.isBlank()) {
            return null;
        }
        return resilience.execute("sns", "get subscription attribute", () ->
                sns.getSubscriptionAttributes(GetSubscriptionAttributesRequest.builder()
                                .subscriptionArn(subscriptionArn)
                                .build())
                        .attributes()
                        .get(attribute), () -> null);
    }

    public record SnsOverview(String topicName, String topicArn,
                              List<SubscriptionSnapshot> subscriptions) {}

    public record SubscriptionSnapshot(String subscriptionArn, String protocol, String endpoint,
                                       String rawMessageDelivery, boolean pendingConfirmation) {}
}
