package dev.we13ailab.flashsale.demo;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.messaging.NotificationWorkConsumer;
import dev.we13ailab.flashsale.messaging.OrderWorkConsumer;
import dev.we13ailab.flashsale.messaging.OutboxPublisher;
import dev.we13ailab.flashsale.messaging.TimelineWorkConsumer;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.model.OrderInvoice;
import dev.we13ailab.flashsale.model.OrderInvoiceUrl;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.model.Product;
import dev.we13ailab.flashsale.model.TimelineEntry;
import dev.we13ailab.flashsale.service.CatalogService;
import dev.we13ailab.flashsale.service.InvoiceService;
import dev.we13ailab.flashsale.service.OrderService;
import dev.we13ailab.flashsale.service.OrderTimelineService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class DemoJourneyService {
    private final MessagingProperties props;
    private final CatalogService catalog;
    private final OrderService orders;
    private final OutboxPublisher publisher;
    private final OrderWorkConsumer orderWork;
    private final TimelineWorkConsumer timelineWork;
    private final NotificationWorkConsumer notificationWork;
    private final OrderTimelineService timeline;
    private final InvoiceService invoices;
    private final SesDemoService ses;
    private final DemoActivityRecorder activity;

    public DemoJourneyService(MessagingProperties props, CatalogService catalog,
                              OrderService orders, OutboxPublisher publisher,
                              OrderWorkConsumer orderWork, TimelineWorkConsumer timelineWork,
                              NotificationWorkConsumer notificationWork,
                              OrderTimelineService timeline, InvoiceService invoices,
                              SesDemoService ses, DemoActivityRecorder activity) {
        this.props = props;
        this.catalog = catalog;
        this.orders = orders;
        this.publisher = publisher;
        this.orderWork = orderWork;
        this.timelineWork = timelineWork;
        this.notificationWork = notificationWork;
        this.timeline = timeline;
        this.invoices = invoices;
        this.ses = ses;
        this.activity = activity;
    }

    public DemoJourneyResult run(DemoJourneyRequest request) {
        if (!props.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Messaging is disabled; enable app.messaging.enabled for the demo journey");
        }
        JourneyInput input = normalize(request);
        long journeyStart = System.nanoTime();
        List<DemoStep> steps = new ArrayList<>();
        activity.info("journey", "started", "Full order journey started",
                Map.of("customerId", input.customerId()));

        long stepStart = System.nanoTime();
        Product product = catalog.create("dashboard-" + UUID.randomUUID().toString().substring(0, 8),
                input.productName(), input.priceCents());
        Product stocked = catalog.adjustStock(product.id(), input.quantity());
        Map<String, Object> productData = new LinkedHashMap<>();
        productData.put("productId", product.id());
        productData.put("sku", product.sku());
        productData.put("availableQuantity", stocked.availableQuantity());
        steps.add(step("Create product and reserve stock in MySQL", "ok",
                "Product #" + product.id() + " has " + stocked.availableQuantity()
                        + " unit(s) available", stepStart, productData));

        stepStart = System.nanoTime();
        String idempotencyKey = "journey-" + UUID.randomUUID();
        OrderService.CreateResult created = orders.create(input.customerId(), product.id(),
                input.quantity(), idempotencyKey);
        Order order = created.order();
        Map<String, Object> orderData = new LinkedHashMap<>();
        orderData.put("orderId", order.id());
        orderData.put("idempotencyKey", idempotencyKey);
        orderData.put("status", order.status());
        steps.add(step("POST order transaction + outbox row", "ok",
                "Order " + order.id() + " committed as " + order.status()
                        + "; outbox event persisted in the same transaction",
                stepStart, orderData));

        stepStart = System.nanoTime();
        OutboxPublisher.PublishSummary firstPublish = publisher.publishPending();
        steps.add(step("Publish outbox event to SNS and SQS", firstPublish.failed() == 0 ? "ok" : "error",
                "Published " + firstPublish.published() + " event(s); order work routed to "
                        + props.sqs().orderWorkQueue() + " and status routed to SNS",
                stepStart, firstPublish));

        stepStart = System.nanoTime();
        Order confirmed = orders.get(order.id());
        for (int attempt = 0; attempt < 5 && confirmed.status() == OrderStatus.PLACED; attempt++) {
            orderWork.pollOnce();
            confirmed = orders.get(order.id());
        }
        boolean confirmedOk = confirmed.status() == OrderStatus.CONFIRMED;
        Map<String, Object> workerData = new LinkedHashMap<>();
        workerData.put("eventType", "order.placed");
        workerData.put("resultStatus", confirmed.status());
        workerData.put("queue", props.sqs().orderWorkQueue());
        steps.add(step("Order worker processes SQS message", confirmedOk ? "ok" : "error",
                confirmedOk
                        ? "Order confirmed in one locked MySQL transaction; new outbox row written"
                        : "Order is still " + confirmed.status() + " after polling the worker",
                stepStart, workerData));

        stepStart = System.nanoTime();
        OutboxPublisher.PublishSummary secondPublish = publisher.publishPending();
        steps.add(step("Publish order.status.changed outbox event to SNS",
                secondPublish.failed() == 0 ? "ok" : "error",
                "Published " + secondPublish.published() + " status event(s) to topic "
                        + props.sns().orderEventsTopic(),
                stepStart, secondPublish));

        stepStart = System.nanoTime();
        List<TimelineEntry> timelineEntries = orderTimeline(order.id());
        for (int attempt = 0; attempt < 6 && timelineEntries.size() < 2; attempt++) {
            timelineWork.pollOnce();
            timelineEntries = orderTimeline(order.id());
        }
        Map<String, Object> timelineData = new LinkedHashMap<>();
        timelineData.put("table", props.dynamodb().timelineTable());
        timelineData.put("entries", timelineEntries.size());
        steps.add(step("Timeline worker projects SNS events into DynamoDB",
                timelineEntries.size() >= 2 ? "ok" : "error",
                timelineEntries.size() + " timeline event(s) stored for order " + order.id(),
                stepStart, timelineData));

        stepStart = System.nanoTime();
        List<SesDemoService.CapturedEmail> emails = emailsFor(order.id());
        for (int attempt = 0; attempt < 6 && emails.isEmpty(); attempt++) {
            notificationWork.pollOnce();
            emails = emailsFor(order.id());
        }
        Map<String, Object> emailData = new LinkedHashMap<>();
        emailData.put("capturedEmails", emails.size());
        emailData.put("queue", props.sns().notificationQueue());
        steps.add(step("Notification worker reads SNS fanout queue and sends SES email",
                !emails.isEmpty() ? "ok" : "error",
                emails.size() + " captured email(s) mention order " + order.id(),
                stepStart, emailData));

        stepStart = System.nanoTime();
        OrderInvoice invoice = invoices.create(order.id());
        OrderInvoiceUrl invoiceUrl = invoices.invoiceUrl(order.id());
        Map<String, Object> invoiceData = new LinkedHashMap<>();
        invoiceData.put("bucket", invoice.bucket());
        invoiceData.put("objectKey", invoice.objectKey());
        invoiceData.put("presignedUrl", invoiceUrl.url());
        steps.add(step("Store invoice JSON in S3 and create presigned URL", "ok",
                "Object " + invoice.objectKey() + " uploaded to " + invoice.bucket(),
                stepStart, invoiceData));

        boolean ok = confirmedOk && timelineEntries.size() >= 2 && !emails.isEmpty();
        long durationMs = Math.max(0, (System.nanoTime() - journeyStart) / 1_000_000);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("orderId", order.id());
        summary.put("ok", ok);
        summary.put("durationMs", durationMs);
        activity.record("journey", "completed", ok ? "ok" : "error",
                ok ? "Full order journey completed across all AWS services"
                        : "Order journey finished with pending steps",
                summary);
        return new DemoJourneyResult(ok, durationMs, confirmed, stocked, steps,
                timelineEntries, invoice, invoiceUrl, emails);
    }

    private List<TimelineEntry> orderTimeline(String orderId) {
        try {
            return timeline.timeline(orderId);
        } catch (ApiException unavailable) {
            if (unavailable.status() == HttpStatus.NOT_FOUND) {
                return List.of();
            }
            throw unavailable;
        }
    }

    private List<SesDemoService.CapturedEmail> emailsFor(String orderId) {
        return ses.capturedEmails().stream()
                .filter(email -> contains(email.subject(), orderId)
                        || contains(email.textBody(), orderId))
                .toList();
    }

    private static boolean contains(String text, String value) {
        return text != null && text.contains(value);
    }

    private static DemoStep step(String label, String status, String detail, long startNanos,
                                 Object data) {
        long durationMs = Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
        return new DemoStep(label, status, detail, durationMs, data);
    }

    private static JourneyInput normalize(DemoJourneyRequest request) {
        String customerId = request == null || request.customerId() == null
                || request.customerId().isBlank()
                ? "demo-customer" : request.customerId().trim();
        String productName = request == null || request.productName() == null
                || request.productName().isBlank()
                ? "Demo flash-sale item" : request.productName().trim();
        long priceCents = request == null || request.priceCents() <= 0
                ? 1999 : request.priceCents();
        int quantity = request == null || request.quantity() <= 0
                ? 2 : Math.min(request.quantity(), 50);
        if (customerId.length() > 80) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "customerId must be at most 80 characters");
        }
        if (productName.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "productName must be at most 200 characters");
        }
        if (priceCents > 10_000_000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "priceCents is too large");
        }
        return new JourneyInput(customerId, productName, priceCents, quantity);
    }

    private record JourneyInput(String customerId, String productName, long priceCents, int quantity) {}

    public record DemoJourneyRequest(String customerId, String productName, long priceCents,
                                     int quantity) {}

    public record DemoJourneyResult(boolean ok, long durationMs, Order order, Product product,
                                    List<DemoStep> steps, List<TimelineEntry> timeline,
                                    OrderInvoice invoice, OrderInvoiceUrl invoiceUrl,
                                    List<SesDemoService.CapturedEmail> emails) {}
}
