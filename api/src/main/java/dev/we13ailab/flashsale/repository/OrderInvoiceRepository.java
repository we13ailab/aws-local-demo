package dev.we13ailab.flashsale.repository;

import dev.we13ailab.flashsale.entity.OrderInvoiceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderInvoiceRepository extends JpaRepository<OrderInvoiceEntity, String> {
}
