package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.AwsProperties;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.CreateTopicRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

@Component
public class AwsResourceIdentifiers {
    private final AwsProperties aws;
    private final SqsClient sqs;
    private final SnsClient sns;
    private final ConcurrentHashMap<String, String> queueUrls = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> queueArns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> topicArns = new ConcurrentHashMap<>();

    public AwsResourceIdentifiers(AwsProperties aws, SqsClient sqs, SnsClient sns) {
        this.aws = aws;
        this.sqs = sqs;
        this.sns = sns;
    }

    public String queueUrl(String queueName) {
        return queueUrls.computeIfAbsent(queueName, name -> {
            if (aws.hasEndpointOverride()) {
                return endpoint() + "/" + aws.accountId() + "/" + name;
            }
            return sqs.getQueueUrl(builder -> builder.queueName(name)).queueUrl();
        });
    }

    public void registerQueueUrl(String queueName, String queueUrl) {
        if (aws.hasEndpointOverride()) {
            queueUrls.put(queueName, endpoint() + "/" + aws.accountId() + "/" + queueName);
        } else {
            queueUrls.put(queueName, queueUrl);
        }
    }

    public String queueArn(String queueName) {
        return queueArns.computeIfAbsent(queueName, name -> {
            if (aws.hasEndpointOverride()) {
                return "arn:aws:sqs:" + aws.region() + ":" + aws.accountId() + ":" + name;
            }
            return sqs.getQueueAttributes(GetQueueAttributesRequest.builder()
                            .queueUrl(queueUrl(name))
                            .attributeNames(QueueAttributeName.QUEUE_ARN)
                            .build())
                    .attributes()
                    .get(QueueAttributeName.QUEUE_ARN);
        });
    }

    public String topicArn(String topicName) {
        return topicArns.computeIfAbsent(topicName, name -> {
            if (aws.hasEndpointOverride()) {
                return "arn:aws:sns:" + aws.region() + ":" + aws.accountId() + ":" + name;
            }
            return sns.createTopic(CreateTopicRequest.builder().name(name).build()).topicArn();
        });
    }

    public void registerTopicArn(String topicName, String arn) {
        topicArns.put(topicName, arn);
    }

    private String endpoint() {
        String endpoint = aws.endpoint();
        return endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
    }
}
