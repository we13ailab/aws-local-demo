package dev.we13ailab.flashsale.entity;

import dev.we13ailab.flashsale.model.OrderInvoice;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "order_invoices")
public class OrderInvoiceEntity {
    @Id
    @Column(name = "order_id", length = 36)
    private String orderId;

    @Column(name = "object_key", nullable = false, length = 255)
    private String objectKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OrderInvoiceEntity() {
    }

    public static OrderInvoiceEntity create(String orderId, String objectKey) {
        OrderInvoiceEntity invoice = new OrderInvoiceEntity();
        invoice.orderId = orderId;
        invoice.objectKey = objectKey;
        invoice.createdAt = Instant.now();
        return invoice;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getObjectKey() {
        return objectKey;
    }

    public OrderInvoice toModel(String bucket) {
        return new OrderInvoice(orderId, bucket, objectKey, createdAt);
    }
}
