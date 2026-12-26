package dev.we13ailab.flashsale.demo;

import dev.we13ailab.flashsale.config.AwsProperties;
import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.config.PlatformProperties;
import dev.we13ailab.flashsale.config.Phase6Properties;
import dev.we13ailab.flashsale.config.Phase7Properties;
import dev.we13ailab.flashsale.config.RedisFeatureProperties;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.repository.OrderInvoiceRepository;
import dev.we13ailab.flashsale.repository.OrderRepository;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import dev.we13ailab.flashsale.repository.ProductRepository;
import dev.we13ailab.flashsale.repository.WorkerReceiptRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DemoOverviewService {
    private final Environment environment;
    private final AwsProperties aws;
    private final MessagingProperties messaging;
    private final PlatformProperties platform;
    private final RedisFeatureProperties redis;
    private final Phase6Properties phase6;
    private final Phase7Properties phase7;
    private final ProductRepository products;
    private final OrderRepository orders;
    private final OutboxRepository outbox;
    private final WorkerReceiptRepository receipts;
    private final OrderInvoiceRepository invoices;

    public DemoOverviewService(Environment environment, AwsProperties aws,
                               MessagingProperties messaging, PlatformProperties platform,
                               RedisFeatureProperties redis, Phase6Properties phase6, Phase7Properties phase7,
                               ProductRepository products,
                               OrderRepository orders, OutboxRepository outbox,
                               WorkerReceiptRepository receipts, OrderInvoiceRepository invoices) {
        this.environment = environment;
        this.aws = aws;
        this.messaging = messaging;
        this.platform = platform;
        this.redis = redis;
        this.phase6 = phase6;
        this.phase7 = phase7;
        this.products = products;
        this.orders = orders;
        this.outbox = outbox;
        this.receipts = receipts;
        this.invoices = invoices;
    }

    public DemoOverview overview() {
        String[] active = environment.getActiveProfiles();
        List<String> profiles = active.length == 0 ? List.of("default") : List.of(active);
        String publicEndpoint = publicEndpoint();
        String flociConsole = aws.hasEndpointOverride() && publicEndpoint != null
                ? trimSlash(publicEndpoint) + "/_floci/ui"
                : null;
        DemoOverview.Counts counts = new DemoOverview.Counts(
                products.count(),
                orders.count(),
                outbox.countByPublishedAtIsNull(),
                outbox.countByPublishedAtIsNotNull(),
                receipts.count(),
                receipts.countByMessageType("timeline"),
                receipts.countByMessageType("email"),
                receipts.countByMessageType("sqs.probe"),
                invoices.count());
        List<Order> recentOrders = orders.findTop10ByOrderByCreatedAtDesc()
                .stream()
                .map(entity -> entity.toModel())
                .toList();
        return new DemoOverview(
                environment.getProperty("spring.application.name", "flashsale-api"),
                profiles,
                aws.region(),
                aws.endpoint(),
                publicEndpoint,
                aws.accountId(),
                messaging.enabled(),
                messaging.schedulingEnabled(),
                messaging.provisionResources(),
                redis.enabled(),
                counts,
                recentOrders,
                services(),
                new DemoOverview.Links("/dashboard", "/swagger-ui.html", "/v3/api-docs",
                        "/actuator/health", flociConsole));
    }

    private List<DemoOverview.ServiceInfo> services() {
        MessagingProperties.Sqs sqs = messaging.sqs();
        MessagingProperties.Sns sns = messaging.sns();
        MessagingProperties.S3 s3 = messaging.s3();
        MessagingProperties.DynamoDb dynamo = messaging.dynamodb();
        MessagingProperties.Ses ses = messaging.ses();

        return List.of(
                service("api", "Spring Boot API", "Phase 0",
                        "Order, inventory, dashboard, and local service controls.",
                        "flashsale-api · " + profilesSummary(), settings(
                                "health", "/actuator/health", "dashboard", "/dashboard", "OpenAPI", "/v3/api-docs")),
                service("mysql", "MySQL / Flyway", "Phase 1",
                        "Transactional catalog, stock, orders, idempotency, and outbox storage.",
                        "Flyway-managed relational database", settings(
                                "products", String.valueOf(products.count()), "orders", String.valueOf(orders.count()),
                                "open-in-view", "disabled")),
                service("redis", "Redis", "Phase 2",
                        "Product cache, best-effort reservation leases, and order rate limiting.",
                        redis.enabled() ? "enabled" : "disabled", settings(
                                "feature enabled", String.valueOf(redis.enabled()),
                                "product TTL", redis.productTtl().toString(),
                                "reservation TTL", redis.reservationTtl().toString())),
                service("sqs", "Amazon SQS", "Phase 3",
                        "Outbox work queue with visibility timeouts, retries, and dead-letter redrive.",
                        sqs.orderWorkQueue(), settings(
                                "work queue", sqs.orderWorkQueue(),
                                "dead-letter queue", sqs.orderWorkDlq(),
                                "max receive count", String.valueOf(sqs.maxReceiveCount()),
                                "visibility timeout", sqs.visibilityTimeoutMs() + " ms")),
                service("sns", "Amazon SNS", "Phase 4",
                        "Order status fanout to independent timeline and notification consumers.",
                        sns.orderEventsTopic(), settings(
                                "topic", sns.orderEventsTopic(),
                                "timeline queue", sns.timelineQueue(),
                                "notification queue", sns.notificationQueue())),
                service("dynamodb", "Amazon DynamoDB", "Phase 4",
                        "Derived order timeline keyed by order ID and time-ordered event key.",
                        dynamo.timelineTable(), settings(
                                "table", dynamo.timelineTable(),
                                "partition key", "orderId",
                                "sort key", "eventKey")),
                service("s3", "Amazon S3", "Phase 4",
                        "Private invoice bucket with short-lived presigned downloads.",
                        s3.invoicesBucket(), settings(
                                "bucket", s3.invoicesBucket(),
                                "presign TTL", s3.presignTtl().toString())),
                service("ses", "Amazon SES", "Phase 4",
                        "Order status emails delivered by the notification worker and captured locally.",
                        ses.fromAddress(), settings(
                                "from address", ses.fromAddress(),
                                "default recipient", ses.toAddress())),
                service("rds", "Amazon RDS", "Phase 5",
                        "Floci RDS MySQL with Flyway migrations; the returned endpoint and port feed Spring Data JPA.",
                        platform.rds().databaseName() + " @ " + platform.rds().instanceIdentifier(),
                        settings(
                                "instance", platform.rds().instanceIdentifier(),
                                "engine", platform.rds().engine(),
                                "database", platform.rds().databaseName(),
                                "managed datasource", String.valueOf(platform.rds().managed()))),
                service("secretsmanager", "AWS Secrets Manager", "Phase 5",
                        "Database and signing credentials loaded at startup; local probes report read status only.",
                        platform.secrets().dbSecretId(), settings(
                                "database secret", platform.secrets().dbSecretId(),
                                "signing secret", platform.secrets().signingSecretId())),
                service("ssm", "AWS Systems Manager", "Phase 5",
                        "Non-secret feature switches and notification templates cached from Parameter Store.",
                        platform.ssm().maxOrderQuantityParameter(), settings(
                                "max order quantity parameter", platform.ssm().maxOrderQuantityParameter(),
                                "notification template", platform.ssm().notificationSubjectTemplateParameter(),
                                "cache TTL", platform.ssm().cacheTtl().toString())),
                service("kms", "AWS KMS", "Phase 5",
                        "Customer-managed key for encrypt/decrypt and SSE-KMS S3 probe objects.",
                        platform.kms().keyAlias(), settings(
                                "key alias", platform.kms().keyAlias(),
                                "description", platform.kms().keyDescription())),
                service("iam", "AWS IAM & STS", "Phase 5",
                        "Separate API, order worker, and notification worker roles identified through STS.",
                        platform.iam().apiRoleName(), settings(
                                "API role", platform.iam().apiRoleName(),
                                "order worker role", platform.iam().orderWorkerRoleName(),
                                "notification worker role", platform.iam().notificationRoleName())),
                service("eventbridge", "Amazon EventBridge", "Phase 6",
                        "Scheduled reservation-expiry rule targeting a durable SQS work queue.",
                        phase6.expiry().ruleName(), settings(
                                "enabled", String.valueOf(phase6.expiry().enabled()),
                                "schedule", phase6.expiry().scheduleExpression(),
                                "queue", phase6.expiry().queue(),
                                "dead-letter queue", phase6.expiry().deadLetterQueue())),
                service("cognito", "Amazon Cognito", "Phase 6",
                        "RS256 access-token validation and customer ownership for order APIs.",
                        phase6.cognito().userPoolName(), settings(
                                "enabled", String.valueOf(phase6.cognito().enabled()),
                                "user pool", phase6.cognito().userPoolId() == null
                                        || phase6.cognito().userPoolId().isBlank()
                                        ? phase6.cognito().userPoolName() : phase6.cognito().userPoolId(),
                                "app client", phase6.cognito().appClientName())),
                service("cloudwatch", "Amazon CloudWatch Logs", "Phase 6",
                        "Structured local log probe and application logging configuration.",
                        phase6.cloudWatch().logGroup(), settings(
                                "log group", phase6.cloudWatch().logGroup(),
                                "log stream", phase6.cloudWatch().logStream())),
                service("ecr", "Amazon ECR", "Phase 7",
                        "Container image repository used by the local EKS deployment.",
                        phase7.ecrRepository(), settings(
                                "repository", phase7.ecrRepository(),
                                "dashboard status", String.valueOf(phase7.dashboardEnabled()))),
                service("eks", "Amazon EKS", "Phase 7",
                        "Floci-managed k3s cluster running separate API and worker deployments.",
                        phase7.clusterName(), settings(
                                "cluster", phase7.clusterName(),
                                "namespace", phase7.namespace(),
                                "Helm release", phase7.releaseName())),
                service("helm", "Helm deployment", "Phase 7",
                        "Versioned chart deploys API and background workers, with rollout status in this dashboard.",
                        phase7.releaseName(), settings(
                                "release", phase7.releaseName(),
                                "namespace", phase7.namespace(),
                                "dashboard status", String.valueOf(phase7.dashboardEnabled()))));
    }

    private String profilesSummary() {
        String[] active = environment.getActiveProfiles();
        return active.length == 0 ? "default" : String.join(",", active);
    }

    private static DemoOverview.ServiceInfo service(String id, String name, String phase,
                                                    String description, String resource,
                                                    Map<String, String> settings) {
        return new DemoOverview.ServiceInfo(id, name, phase, description, resource, settings);
    }

    private static Map<String, String> settings(String... pairs) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            values.put(pairs[i], pairs[i + 1]);
        }
        return values;
    }

    private String publicEndpoint() {
        if (aws.publicEndpoint() != null && !aws.publicEndpoint().isBlank()) {
            return aws.publicEndpoint();
        }
        return aws.hasEndpointOverride() ? aws.endpoint() : null;
    }

    private static String trimSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
