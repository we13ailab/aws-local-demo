package dev.we13ailab.flashsale.messaging;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.SubscribeRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.SqsException;
import tools.jackson.databind.ObjectMapper;

@Component
public class AwsResourceProvisioner {
    private static final Logger log = LoggerFactory.getLogger(AwsResourceProvisioner.class);
    private final MessagingProperties messaging;
    private final SqsClient sqs;
    private final SnsClient sns;
    private final DynamoDbClient dynamo;
    private final S3Client s3;
    private final SesClient ses;
    private final AwsResourceIdentifiers identifiers;
    private final ObjectMapper json;
    private final DemoActivityRecorder activity;

    public AwsResourceProvisioner(MessagingProperties messaging, SqsClient sqs, SnsClient sns,
                                  DynamoDbClient dynamo, S3Client s3, SesClient ses,
                                  AwsResourceIdentifiers identifiers, ObjectMapper json,
                                  DemoActivityRecorder activity) {
        this.messaging = messaging;
        this.sqs = sqs;
        this.sns = sns;
        this.dynamo = dynamo;
        this.s3 = s3;
        this.ses = ses;
        this.identifiers = identifiers;
        this.json = json;
        this.activity = activity;
    }

    @PostConstruct
    public void provisionOnStartup() {
        if (!messaging.provisionResources()) {
            return;
        }
        provisionAll();
    }

    public void provisionAll() {
        step("order-work queues", () -> provisionOrderWorkQueues());
        step("sns fanout resources", () -> provisionSnsFanout());
        step("order timeline table", () -> provisionTimelineTable());
        step("invoice bucket", () -> provisionInvoiceBucket());
        step("ses identities", () -> provisionSesIdentities());
    }

    private void provisionOrderWorkQueues() {
        MessagingProperties.Sqs sqsProps = messaging.sqs();
        provisionQueue(sqsProps.orderWorkDlq(), sqsProps.visibilityTimeoutMs(), null, 0, null);
        provisionQueue(sqsProps.orderWorkQueue(), sqsProps.visibilityTimeoutMs(),
                sqsProps.orderWorkDlq(), sqsProps.maxReceiveCount(), null);
    }

    private void provisionSnsFanout() {
        MessagingProperties.Sns snsProps = messaging.sns();
        String topicArn = sns.createTopic(builder -> builder.name(snsProps.orderEventsTopic())).topicArn();
        identifiers.registerTopicArn(snsProps.orderEventsTopic(), topicArn);

        provisionQueue(snsProps.timelineDlq(), snsProps.visibilityTimeoutMs(), null, 0, null);
        provisionQueue(snsProps.timelineQueue(), snsProps.visibilityTimeoutMs(),
                snsProps.timelineDlq(), snsProps.maxReceiveCount(),
                queuePolicy(snsProps.timelineQueue(), topicArn));

        provisionQueue(snsProps.notificationDlq(), snsProps.visibilityTimeoutMs(), null, 0, null);
        provisionQueue(snsProps.notificationQueue(), snsProps.visibilityTimeoutMs(),
                snsProps.notificationDlq(), snsProps.maxReceiveCount(),
                queuePolicy(snsProps.notificationQueue(), topicArn));

        subscribeQueue(topicArn, snsProps.timelineQueue());
        subscribeQueue(topicArn, snsProps.notificationQueue());
    }

    private void provisionQueue(String name, long visibilityTimeoutMs, String deadLetterQueue,
                                int maxReceiveCount, String policy) {
        if (!queueExists(name)) {
            var response = sqs.createQueue(CreateQueueRequest.builder().queueName(name).build());
            identifiers.registerQueueUrl(name, response.queueUrl());
        }
        Map<String, String> attributes = new HashMap<>();
        attributes.put("VisibilityTimeout", String.valueOf(Math.max(1, (visibilityTimeoutMs + 999) / 1000)));
        if (deadLetterQueue != null) {
            String redrivePolicy = "{\"deadLetterTargetArn\":\"" + identifiers.queueArn(deadLetterQueue)
                    + "\",\"maxReceiveCount\":\"" + maxReceiveCount + "\"}";
            attributes.put("RedrivePolicy", redrivePolicy);
        }
        if (policy != null) {
            attributes.put("Policy", policy);
        }
        sqs.setQueueAttributes(builder -> builder
                .queueUrl(identifiers.queueUrl(name))
                .attributesWithStrings(attributes));
    }

    private boolean queueExists(String name) {
        try {
            sqs.getQueueUrl(builder -> builder.queueName(name));
            return true;
        } catch (SqsException notFound) {
            return false;
        }
    }

    private String queuePolicy(String queueName, String topicArn) {
        try {
            String queueArn = json.writeValueAsString(identifiers.queueArn(queueName));
            String topic = json.writeValueAsString(topicArn);
            return "{\"Version\":\"2012-10-17\",\"Statement\":[{\"Sid\":\"AllowOrderEventFanout\","
                    + "\"Effect\":\"Allow\",\"Principal\":{\"Service\":\"sns.amazonaws.com\"},"
                    + "\"Action\":\"sqs:SendMessage\",\"Resource\":" + queueArn + ","
                    + "\"Condition\":{\"ArnEquals\":{\"aws:SourceArn\":" + topic + "}}}]}";
        } catch (RuntimeException error) {
            throw new IllegalStateException("Unable to build SQS access policy for " + queueName, error);
        }
    }

    private void subscribeQueue(String topicArn, String queueName) {
        String queueArn = identifiers.queueArn(queueName);
        sns.subscribe(SubscribeRequest.builder()
                .topicArn(topicArn)
                .protocol("sqs")
                .endpoint(queueArn)
                .attributes(Map.of("RawMessageDelivery", "true"))
                .build());
    }

    private void provisionTimelineTable() {
        String tableName = messaging.dynamodb().timelineTable();
        try {
            dynamo.describeTable(builder -> builder.tableName(tableName));
        } catch (DynamoDbException missing) {
            try {
                dynamo.createTable(CreateTableRequest.builder()
                        .tableName(tableName)
                        .billingMode(BillingMode.PAY_PER_REQUEST)
                        .attributeDefinitions(
                                AttributeDefinition.builder()
                                        .attributeName("orderId")
                                        .attributeType(ScalarAttributeType.S)
                                        .build(),
                                AttributeDefinition.builder()
                                        .attributeName("eventKey")
                                        .attributeType(ScalarAttributeType.S)
                                        .build())
                        .keySchema(
                                KeySchemaElement.builder()
                                        .attributeName("orderId")
                                        .keyType(KeyType.HASH)
                                        .build(),
                                KeySchemaElement.builder()
                                        .attributeName("eventKey")
                                        .keyType(KeyType.RANGE)
                                        .build())
                        .build());
            } catch (DynamoDbException error) {
                if (error.awsErrorDetails() == null
                        || !"ResourceInUseException".equals(error.awsErrorDetails().errorCode())) {
                    throw error;
                }
            }
        }
    }

    private void provisionInvoiceBucket() {
        String bucket = messaging.s3().invoicesBucket();
        try {
            s3.headBucket(builder -> builder.bucket(bucket));
        } catch (S3Exception error) {
            if (error.statusCode() == 404) {
                s3.createBucket(builder -> builder.bucket(bucket));
            } else {
                throw error;
            }
        }
    }

    private void provisionSesIdentities() {
        String from = messaging.ses().fromAddress();
        if (from != null && !from.isBlank()) {
            ses.verifyEmailIdentity(builder -> builder.emailAddress(from));
        }
        String to = messaging.ses().toAddress();
        if (to != null && !to.isBlank() && !to.equals(from)) {
            ses.verifyEmailIdentity(builder -> builder.emailAddress(to));
        }
    }

    private void step(String name, Runnable action) {
        try {
            action.run();
            log.atInfo().addKeyValue("resource", name).log("Provisioned local AWS resource");
            activity.success("setup", "provision resource",
                    "Provisioned local AWS resource", Map.of("resource", name));
        } catch (RuntimeException error) {
            log.atWarn().addKeyValue("resource", name).setCause(error)
                    .log("Local AWS resource provisioning failed");
            activity.error("setup", "provision resource",
                    "Local AWS resource provisioning failed",
                    Map.of("resource", name, "reason", String.valueOf(error.getMessage())));
        }
    }
}
