package dev.we13ailab.flashsale.platform;

import dev.we13ailab.flashsale.config.AwsProperties;
import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.config.PlatformProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.resilience.AwsResilience;
import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.iam.IamClient;
import software.amazon.awssdk.services.iam.model.CreateRoleRequest;
import software.amazon.awssdk.services.iam.model.IamException;
import software.amazon.awssdk.services.iam.model.PutRolePolicyRequest;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.ParameterType;
import software.amazon.awssdk.services.ssm.model.PutParameterRequest;
import tools.jackson.databind.ObjectMapper;

@Component
public class PlatformResourceProvisioner {
    private static final Logger log = LoggerFactory.getLogger(PlatformResourceProvisioner.class);
    private final PlatformProperties platform;
    private final MessagingProperties messaging;
    private final AwsProperties aws;
    private final SecretsService secrets;
    private final SsmClient ssm;
    private final KmsService kms;
    private final IamClient iam;
    private final ObjectMapper json;
    private final DemoActivityRecorder activity;
    private final AwsResilience resilience;

    public PlatformResourceProvisioner(PlatformProperties platform, MessagingProperties messaging,
                                       AwsProperties aws, SecretsService secrets, SsmClient ssm,
                                       KmsService kms, IamClient iam, ObjectMapper json,
                                       DemoActivityRecorder activity, AwsResilience resilience) {
        this.platform = platform;
        this.messaging = messaging;
        this.aws = aws;
        this.secrets = secrets;
        this.ssm = ssm;
        this.kms = kms;
        this.iam = iam;
        this.json = json;
        this.activity = activity;
        this.resilience = resilience;
    }

    @PostConstruct
    public void provisionOnStartup() {
        if (!platform.provisionResources()) {
            return;
        }
        step("secrets", this::provisionSecrets);
        step("ssm parameters", this::provisionParameters);
        step("kms key", () -> kms.ensureKey());
        step("iam workload roles", () -> provisionIamRoles(kms.ensureKey()));
    }

    private void provisionSecrets() {
        String dbUsername = required(platform.rds().masterUsername(), "RDS master username");
        String dbPassword = required(platform.rds().masterUserPassword(), "RDS master password");
        secrets.ensureSecret(platform.secrets().dbSecretId(), Map.of(
                "username", dbUsername,
                "password", dbPassword));
        secrets.ensureSecret(platform.secrets().signingSecretId(), Map.of(
                "keyId", "local-signing-key",
                "secret", UUID.randomUUID().toString()));
    }

    private void provisionParameters() {
        putParameter(platform.ssm().maxOrderQuantityParameter(), "5",
                "Maximum order quantity feature switch for the flash-sale demo");
        putParameter(platform.ssm().notificationSubjectTemplateParameter(),
                "Flash sale order {status} ({orderId})",
                "Non-secret notification subject template");
    }

    private void putParameter(String name, String value, String description) {
        if (name == null || name.isBlank()) {
            return;
        }
        resilience.executeRequired("ssm", "provision parameter " + name, () -> {
            ssm.putParameter(PutParameterRequest.builder()
                    .name(name)
                    .value(value)
                    .description(description)
                    .type(ParameterType.STRING)
                    .overwrite(true)
                    .build());
            return true;
        });
    }

    private void provisionIamRoles(KmsService.KeyInfo key) {
        String trustPolicy = json.writeValueAsString(Map.of(
                "Version", "2012-10-17",
                "Statement", List.of(Map.of(
                        "Effect", "Allow",
                        "Principal", Map.of("Service", "eks.amazonaws.com"),
                        "Action", "sts:AssumeRole"))));
        String keyArn = key.arn() != null ? key.arn()
                : "arn:aws:kms:" + aws.region() + ":" + aws.accountId() + ":key/" + key.keyId();
        String secretPrefix = "arn:aws:secretsmanager:" + aws.region() + ":" + aws.accountId()
                + ":secret:";
        String parameterPrefix = "arn:aws:ssm:" + aws.region() + ":" + aws.accountId() + ":parameter";
        String rdsArn = "arn:aws:rds:" + aws.region() + ":" + aws.accountId()
                + ":db:" + platform.rds().instanceIdentifier();
        List<String> secretArns = List.of(
                secretPrefix + platform.secrets().dbSecretId() + "*",
                secretPrefix + platform.secrets().signingSecretId() + "*");
        List<String> parameterArns = List.of(
                parameterPrefix + normalizeParameterName(platform.ssm().maxOrderQuantityParameter()),
                parameterPrefix + normalizeParameterName(platform.ssm().notificationSubjectTemplateParameter()));
        List<String> bucketArns = List.of("arn:aws:s3:::" + messaging.s3().invoicesBucket(),
                "arn:aws:s3:::" + messaging.s3().invoicesBucket() + "/*");
        List<String> sqsQueueNames = List.of(messaging.sqs().orderWorkQueue(), messaging.sqs().orderWorkDlq(),
                messaging.sns().timelineQueue(), messaging.sns().timelineDlq(),
                messaging.sns().notificationQueue(), messaging.sns().notificationDlq());
        List<String> queueArns = sqsQueueNames.stream()
                .map(queue -> "arn:aws:sqs:" + aws.region() + ":" + aws.accountId() + ":" + queue)
                .toList();
        String topicArn = "arn:aws:sns:" + aws.region() + ":" + aws.accountId() + ":"
                + messaging.sns().orderEventsTopic();
        String tableArn = "arn:aws:dynamodb:" + aws.region() + ":" + aws.accountId()
                + ":table/" + messaging.dynamodb().timelineTable();
        String sesArn = "arn:aws:ses:" + aws.region() + ":" + aws.accountId()
                + ":identity/" + messaging.ses().fromAddress();
        List<String> orderQueueArns = List.of(queueArns.get(0), queueArns.get(1));
        List<String> notificationQueueArns = List.of(queueArns.get(4), queueArns.get(5));

        String apiPolicy = policy(
                statement("Allow", List.of("s3:ListBucket", "s3:GetBucketLocation"),
                        List.of(bucketArns.get(0))),
                statement("Allow", List.of("s3:GetObject", "s3:PutObject"),
                        List.of(bucketArns.get(1))),
                statement("Allow", List.of("sqs:GetQueueUrl", "sqs:GetQueueAttributes",
                        "sqs:SendMessage", "sqs:ReceiveMessage", "sqs:DeleteMessage"), queueArns),
                statement("Allow", List.of("sns:Publish"), List.of(topicArn)),
                statement("Allow", List.of("dynamodb:DescribeTable", "dynamodb:PutItem",
                        "dynamodb:Query", "dynamodb:Scan"), List.of(tableArn)),
                statement("Allow", List.of("ses:SendEmail"), List.of(sesArn)),
                statement("Allow", List.of("kms:DescribeKey", "kms:Encrypt", "kms:Decrypt",
                        "kms:GenerateDataKey"), List.of(keyArn)),
                statement("Allow", List.of("secretsmanager:GetSecretValue"), secretArns),
                statement("Allow", List.of("ssm:GetParameter"), parameterArns),
                statement("Allow", List.of("rds:DescribeDBInstances"), List.of(rdsArn)));

        String orderWorkerPolicy = policy(
                statement("Allow", List.of("sqs:GetQueueUrl", "sqs:GetQueueAttributes",
                        "sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility",
                        "sqs:StartMessageMoveTask"), orderQueueArns),
                statement("Allow", List.of("sns:Publish"), List.of(topicArn)),
                statement("Allow", List.of("kms:DescribeKey", "kms:Decrypt"), List.of(keyArn)),
                statement("Allow", List.of("secretsmanager:GetSecretValue"),
                        List.of(secretArns.get(0))),
                statement("Allow", List.of("ssm:GetParameter"), parameterArns),
                statement("Allow", List.of("rds:DescribeDBInstances"), List.of(rdsArn)));

        String notificationWorkerPolicy = policy(
                statement("Allow", List.of("sqs:GetQueueUrl", "sqs:GetQueueAttributes",
                        "sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:ChangeMessageVisibility"),
                        notificationQueueArns),
                statement("Allow", List.of("ses:SendEmail"), List.of(sesArn)),
                statement("Allow", List.of("ssm:GetParameter"), parameterArns));

        ensureRole(platform.iam().apiRoleName(), "flashsale-api-policy", trustPolicy, apiPolicy);
        ensureRole(platform.iam().orderWorkerRoleName(), "flashsale-order-worker-policy",
                trustPolicy, orderWorkerPolicy);
        ensureRole(platform.iam().notificationRoleName(), "flashsale-notification-worker-policy",
                trustPolicy, notificationWorkerPolicy);
    }

    private void ensureRole(String roleName, String policyName, String trustPolicy,
                            String policyDocument) {
        boolean exists = resilience.executeRequired("iam", "check role " + roleName, () -> {
            try {
                iam.getRole(builder -> builder.roleName(roleName));
                return true;
            } catch (IamException missing) {
                String code = missing.awsErrorDetails() == null ? null : missing.awsErrorDetails().errorCode();
                if ("NoSuchEntity".equalsIgnoreCase(code)) {
                    return false;
                }
                throw missing;
            }
        });
        if (!exists) {
            resilience.executeRequired("iam", "create role " + roleName, () -> {
                iam.createRole(CreateRoleRequest.builder()
                        .roleName(roleName)
                        .assumeRolePolicyDocument(trustPolicy)
                        .description("Local Floci workload role for " + roleName)
                        .build());
                return true;
            });
        }
        resilience.executeRequired("iam", "put role policy " + roleName, () -> {
            iam.putRolePolicy(PutRolePolicyRequest.builder()
                    .roleName(roleName)
                    .policyName(policyName)
                    .policyDocument(policyDocument)
                    .build());
            return true;
        });
    }

    private String policy(Map<String, Object>... statements) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("Version", "2012-10-17");
        document.put("Statement", new ArrayList<>(List.of(statements)));
        return json.writeValueAsString(document);
    }

    private static Map<String, Object> statement(String effect, List<String> actions,
                                                  List<String> resources) {
        Map<String, Object> statement = new LinkedHashMap<>();
        statement.put("Effect", effect);
        statement.put("Action", actions);
        statement.put("Resource", resources);
        return statement;
    }

    private static String normalizeParameterName(String name) {
        if (name == null || name.isBlank()) {
            return "";
        }
        return name.startsWith("/") ? name : "/" + name;
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(label + " is not configured");
        }
        return value;
    }

    private void step(String name, Runnable action) {
        try {
            action.run();
            log.atInfo().addKeyValue("resource", name).log("Provisioned local platform resource");
            activity.success("platform", "provision resource",
                    "Provisioned local platform resource", Map.of("resource", name));
        } catch (RuntimeException error) {
            log.atWarn().addKeyValue("resource", name).setCause(error)
                    .log("Local platform resource provisioning failed");
            activity.error("platform", "provision resource",
                    "Local platform resource provisioning failed",
                    Map.of("resource", name, "reason", String.valueOf(error.getMessage())));
            throw new IllegalStateException("Unable to provision required local platform resource: " + name, error);
        }
    }
}
