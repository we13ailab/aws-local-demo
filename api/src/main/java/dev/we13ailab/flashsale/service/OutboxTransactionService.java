package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.entity.OutboxEventEntity;
import dev.we13ailab.flashsale.model.OutboxEventView;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class OutboxTransactionService {
    private final OutboxRepository outbox;

    public OutboxTransactionService(OutboxRepository outbox) {
        this.outbox = outbox;
    }

    public List<OutboxEventView> pending(int limit) {
        int size = Math.max(1, limit);
        return outbox.findByPublishedAtIsNullOrderByCreatedAtAsc(PageRequest.of(0, size))
                .stream()
                .map(event -> new OutboxEventView(event.getId(), event.getAggregateId(),
                        event.getEventType(), event.getPayload(), event.getCreatedAt()))
                .toList();
    }

    @Transactional
    public void markPublished(String eventId, Instant publishedAt) {
        outbox.findById(eventId).ifPresent(event -> event.markPublished(publishedAt));
    }
}
