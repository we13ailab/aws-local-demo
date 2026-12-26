package dev.we13ailab.flashsale.repository;

import dev.we13ailab.flashsale.entity.WorkerReceiptEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkerReceiptRepository extends JpaRepository<WorkerReceiptEntity, String> {
    Optional<WorkerReceiptEntity> findByMessageKey(String messageKey);

    boolean existsByMessageKey(String messageKey);

    long countByMessageType(String messageType);
}
