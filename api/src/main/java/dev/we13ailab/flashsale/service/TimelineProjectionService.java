package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.entity.WorkerReceiptEntity;
import dev.we13ailab.flashsale.messaging.StatusEventMessage;
import dev.we13ailab.flashsale.repository.WorkerReceiptRepository;
import dev.we13ailab.flashsale.storage.DynamoDbTimelineStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TimelineProjectionService {
    private final WorkerReceiptRepository receipts;
    private final DynamoDbTimelineStore store;

    public TimelineProjectionService(WorkerReceiptRepository receipts, DynamoDbTimelineStore store) {
        this.receipts = receipts;
        this.store = store;
    }

    @Transactional
    public boolean project(StatusEventMessage event) {
        String receiptKey = "timeline:" + event.eventId();
        if (receipts.existsByMessageKey(receiptKey)) {
            return false;
        }
        store.put(event);
        receipts.saveAndFlush(WorkerReceiptEntity.processed(
                receiptKey, "timeline", event.orderId(), event.status()));
        return true;
    }
}
