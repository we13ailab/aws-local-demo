package dev.we13ailab.flashsale.repository;

import dev.we13ailab.flashsale.entity.OutboxEventEntity;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxRepository extends JpaRepository<OutboxEventEntity, String> {
    long countByAggregateId(String aggregateId);

    long countByAggregateIdAndEventType(String aggregateId, String eventType);

    long countByEventTypeAndAggregateIdIn(String eventType, Collection<String> aggregateIds);

    Optional<OutboxEventEntity> findFirstByAggregateIdAndEventTypeOrderByCreatedAtDesc(
            String aggregateId, String eventType);

    Page<OutboxEventEntity> findByPublishedAtIsNullOrderByCreatedAtAsc(Pageable pageable);

    long countByPublishedAtIsNull();

    long countByPublishedAtIsNotNull();
}
