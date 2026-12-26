package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.entity.OrderEntity;
import dev.we13ailab.flashsale.entity.OutboxEventEntity;
import dev.we13ailab.flashsale.entity.WorkerReceiptEntity;
import dev.we13ailab.flashsale.messaging.QueueEventMessage;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.repository.OrderRepository;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import dev.we13ailab.flashsale.repository.WorkerReceiptRepository;
import dev.we13ailab.flashsale.util.OrderEventPayload;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkerTransactionService {
    private final OrderRepository orders;
    private final OutboxRepository outbox;
    private final WorkerReceiptRepository receipts;
    private final OrderEventPayload payload;

    public WorkerTransactionService(OrderRepository orders, OutboxRepository outbox,
                                    WorkerReceiptRepository receipts, OrderEventPayload payload) {
        this.orders = orders;
        this.outbox = outbox;
        this.receipts = receipts;
        this.payload = payload;
    }

    @Transactional
    public boolean processOrderEvent(QueueEventMessage message) {
        if (receipts.existsByMessageKey(message.eventId())) {
            return false;
        }
        String status = payload.statusOf(message.payload());
        OrderStatus eventStatus = OrderStatus.valueOf(status);
        OrderEntity order = orders.findForUpdate(message.aggregateId())
                .orElseThrow(() -> new IllegalStateException(
                        "Order not found for work event: " + message.aggregateId()));
        if ("order.placed".equals(message.eventType()) && order.getStatus() == OrderStatus.PLACED) {
            order.confirm();
            orders.saveAndFlush(order);
            outbox.save(OutboxEventEntity.pending(order.getId(), "order.status.changed",
                    payload.status(order.getId(), OrderStatus.CONFIRMED)));
        }
        receipts.saveAndFlush(WorkerReceiptEntity.processed(
                message.eventId(), message.eventType(), message.aggregateId(), eventStatus.name()));
        return true;
    }

    @Transactional
    public boolean recordProbe(String correlationId) {
        if (receipts.existsByMessageKey(correlationId)) {
            return false;
        }
        receipts.saveAndFlush(WorkerReceiptEntity.processed(
                correlationId, "sqs.probe", null, "RECEIVED"));
        return true;
    }
}
