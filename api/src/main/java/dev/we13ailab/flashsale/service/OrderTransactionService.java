package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.cache.ProductCacheInvalidator;
import dev.we13ailab.flashsale.config.Phase6Properties;
import dev.we13ailab.flashsale.entity.OrderEntity;
import dev.we13ailab.flashsale.entity.OutboxEventEntity;
import dev.we13ailab.flashsale.entity.ProductEntity;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.model.OrderStatus;
import dev.we13ailab.flashsale.repository.OrderRepository;
import dev.we13ailab.flashsale.repository.OutboxRepository;
import dev.we13ailab.flashsale.repository.ProductRepository;
import dev.we13ailab.flashsale.util.OrderEventPayload;
import java.util.UUID;
import java.time.Instant;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderTransactionService {
    private final OrderRepository orders;
    private final ProductRepository products;
    private final OutboxRepository outbox;
    private final OrderEventPayload payload;
    private final ProductCacheInvalidator invalidator;
    private final Phase6Properties phase6;

    public OrderTransactionService(OrderRepository orders, ProductRepository products,
                                   OutboxRepository outbox, OrderEventPayload payload,
                                   ProductCacheInvalidator invalidator, Phase6Properties phase6) {
        this.orders = orders;
        this.products = products;
        this.outbox = outbox;
        this.payload = payload;
        this.invalidator = invalidator;
        this.phase6 = phase6;
    }

    @Transactional
    public Order create(String customerId, long productId, int quantity, String key) {
        ProductEntity product = products.findById(productId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Product not found"));
        long unitPriceCents = product.getPriceCents();
        if (products.reserve(productId, quantity) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "Insufficient stock");
        }
        OrderEntity order = OrderEntity.placed(customerId, productId, quantity, unitPriceCents, key,
                Instant.now().plus(phase6.expiry().reservationTtl()));
        orders.saveAndFlush(order);
        UUID orderId = UUID.fromString(order.getId());
        outbox.save(OutboxEventEntity.pending(
                order.getId(), "order.placed", payload.status(orderId, OrderStatus.PLACED)));
        invalidator.invalidateAfterCommit(productId);
        return order.toModel();
    }

    @Transactional
    public CancelOutcome cancel(String id) {
        return cancel(id, null);
    }

    @Transactional
    public CancelOutcome cancel(String id, String expectedCustomerId) {
        OrderEntity order = orders.findForUpdate(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
        if (expectedCustomerId != null && !order.getCustomerId().equals(expectedCustomerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Order belongs to another customer");
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return new CancelOutcome(order.toModel(), false);
        }
        order.cancel();
        orders.saveAndFlush(order);
        products.release(order.getProductId(), order.getQuantity());
        outbox.save(OutboxEventEntity.pending(
                id, "order.cancelled", payload.status(UUID.fromString(id), OrderStatus.CANCELLED)));
        invalidator.invalidateAfterCommit(order.getProductId());
        return new CancelOutcome(order.toModel(), true);
    }

    @Transactional
    public int expireDueReservations() {
        Instant now = Instant.now();
        var due = orders.findExpiredForUpdate(OrderStatus.PLACED, now,
                PageRequest.of(0, Math.max(1, phase6.expiry().batchSize())));
        int expired = 0;
        for (OrderEntity order : due) {
            if (!order.expire()) {
                continue;
            }
            products.release(order.getProductId(), order.getQuantity());
            outbox.save(OutboxEventEntity.pending(order.getId(), "order.expired",
                    payload.status(order.getId(), OrderStatus.EXPIRED)));
            invalidator.invalidateAfterCommit(order.getProductId());
            expired++;
        }
        return expired;
    }

    public record CancelOutcome(Order order, boolean changed) {}
}
