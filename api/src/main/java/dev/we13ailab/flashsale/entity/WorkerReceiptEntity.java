package dev.we13ailab.flashsale.entity;

import dev.we13ailab.flashsale.model.WorkerReceipt;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "worker_receipts")
public class WorkerReceiptEntity {
    @Id
    @Column(name = "message_key", length = 128)
    private String messageKey;

    @Column(name = "message_type", nullable = false, length = 64)
    private String messageType;

    @Column(name = "order_id", length = 36)
    private String orderId;

    @Column(length = 24)
    private String status;

    @Column(name = "processed_at", nullable = false, updatable = false)
    private Instant processedAt;

    protected WorkerReceiptEntity() {
    }

    public static WorkerReceiptEntity processed(String messageKey, String messageType,
                                                String orderId, String status) {
        WorkerReceiptEntity receipt = new WorkerReceiptEntity();
        receipt.messageKey = messageKey;
        receipt.messageType = messageType;
        receipt.orderId = orderId;
        receipt.status = status;
        receipt.processedAt = Instant.now();
        return receipt;
    }

    public String getMessageType() {
        return messageType;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getStatus() {
        return status;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public WorkerReceipt toModel() {
        return new WorkerReceipt(messageKey, messageType, orderId, status, processedAt);
    }
}
