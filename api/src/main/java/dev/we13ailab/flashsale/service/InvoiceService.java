package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.config.MessagingProperties;
import dev.we13ailab.flashsale.demo.DemoActivityRecorder;
import dev.we13ailab.flashsale.entity.OrderInvoiceEntity;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.model.OrderInvoice;
import dev.we13ailab.flashsale.model.OrderInvoiceUrl;
import dev.we13ailab.flashsale.repository.OrderInvoiceRepository;
import dev.we13ailab.flashsale.storage.S3DocumentStorage;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class InvoiceService {
    private final OrderService orders;
    private final OrderInvoiceRepository invoices;
    private final S3DocumentStorage storage;
    private final MessagingProperties props;
    private final ObjectMapper json;
    private final DemoActivityRecorder activity;

    public InvoiceService(OrderService orders, OrderInvoiceRepository invoices,
                          S3DocumentStorage storage, MessagingProperties props, ObjectMapper json,
                          DemoActivityRecorder activity) {
        this.orders = orders;
        this.invoices = invoices;
        this.storage = storage;
        this.props = props;
        this.json = json;
        this.activity = activity;
    }

    @Transactional
    public OrderInvoice create(String orderId) {
        return storeInvoice(orders.get(orderId));
    }

    @Transactional
    public OrderInvoice createForCustomer(String orderId, String customerId) {
        return storeInvoice(orders.getForCustomer(orderId, customerId));
    }

    private OrderInvoice storeInvoice(Order order) {
        String orderId = order.id();
        String bucket = props.s3().invoicesBucket();
        var existing = invoices.findById(orderId);
        if (existing.isPresent()) {
            return existing.get().toModel(bucket);
        }
        String objectKey = "invoices/" + orderId + ".json";
        InvoiceDocument document = new InvoiceDocument(order.id(), order.customerId(),
                order.productId(), order.quantity(), order.unitPriceCents(),
                order.unitPriceCents() * order.quantity(), order.status().name(),
                order.createdAt().toString(), Instant.now().toString());
        storage.put(objectKey, json.writeValueAsString(document), "application/json");
        OrderInvoiceEntity saved = invoices.saveAndFlush(
                OrderInvoiceEntity.create(orderId, objectKey));
        activity.success("s3", "store invoice", "Invoice document uploaded to S3",
                java.util.Map.of("bucket", bucket, "objectKey", objectKey,
                        "orderId", orderId));
        return saved.toModel(bucket);
    }

    @Transactional(readOnly = true)
    public OrderInvoiceUrl invoiceUrl(String orderId) {
        return signInvoice(orderId);
    }

    @Transactional(readOnly = true)
    public OrderInvoiceUrl invoiceUrlForCustomer(String orderId, String customerId) {
        orders.getForCustomer(orderId, customerId);
        return signInvoice(orderId);
    }

    private OrderInvoiceUrl signInvoice(String orderId) {
        OrderInvoiceEntity invoice = invoices.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Invoice not found"));
        String url = storage.presignedGetUrl(invoice.getObjectKey());
        long expiresIn = props.s3().presignTtl().toSeconds();
        return new OrderInvoiceUrl(orderId, invoice.getObjectKey(), url, url,
                expiresIn, Instant.now().plus(props.s3().presignTtl()));
    }

    private record InvoiceDocument(String orderId, String customerId, long productId,
                                   int quantity, long unitPriceCents, long totalCents,
                                   String status, String orderCreatedAt, String generatedAt) {}
}
