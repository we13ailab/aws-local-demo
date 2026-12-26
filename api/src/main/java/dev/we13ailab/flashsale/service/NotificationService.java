package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.entity.WorkerReceiptEntity;
import dev.we13ailab.flashsale.messaging.StatusEventMessage;
import dev.we13ailab.flashsale.repository.WorkerReceiptRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {
    private final WorkerReceiptRepository receipts;
    private final SesMailer mailer;

    public NotificationService(WorkerReceiptRepository receipts, SesMailer mailer) {
        this.receipts = receipts;
        this.mailer = mailer;
    }

    @Transactional
    public boolean process(StatusEventMessage event) {
        String receiptKey = "email:" + event.eventId();
        if (receipts.existsByMessageKey(receiptKey)) {
            return false;
        }
        mailer.send(event);
        receipts.saveAndFlush(WorkerReceiptEntity.processed(
                receiptKey, "email", event.orderId(), event.status()));
        return true;
    }
}
