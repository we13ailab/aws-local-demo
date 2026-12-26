package dev.we13ailab.flashsale.repository;

import dev.we13ailab.flashsale.entity.OrderEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.time.Instant;
import dev.we13ailab.flashsale.model.OrderStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<OrderEntity, String> {
    Optional<OrderEntity> findByCustomerIdAndIdempotencyKey(String customerId, String idempotencyKey);

    long countByCustomerIdAndIdempotencyKey(String customerId, String idempotencyKey);

    long countByProductId(long productId);

    List<OrderEntity> findByProductId(long productId);

    List<OrderEntity> findTop10ByOrderByCreatedAtDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderEntity o where o.id = :id")
    Optional<OrderEntity> findForUpdate(@Param("id") String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderEntity o where o.status = :status and o.reservationExpiresAt <= :now "
            + "order by o.reservationExpiresAt asc")
    List<OrderEntity> findExpiredForUpdate(@Param("status") OrderStatus status,
                                           @Param("now") Instant now, Pageable pageable);
}
