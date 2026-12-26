package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.cache.ProductCacheInvalidator;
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

    public OrderTransactionService(OrderRepository orders, ProductRepository products,
                                   OutboxRepository outbox, OrderEventPayload payload,
                                   ProductCacheInvalidator invalidator) {
        this.orders = orders;
        this.products = products;
        this.outbox = outbox;
        this.payload = payload;
        this.invalidator = invalidator;
    }

    @Transactional
    public Order create(String customerId, long productId, int quantity, String key) {
        ProductEntity product = products.findById(productId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Product not found"));
        long unitPriceCents = product.getPriceCents();
        if (products.reserve(productId, quantity) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "Insufficient stock");
        }
        OrderEntity order = OrderEntity.placed(customerId, productId, quantity, unitPriceCents, key);
        orders.saveAndFlush(order);
        UUID orderId = UUID.fromString(order.getId());
        outbox.save(OutboxEventEntity.pending(
                order.getId(), "order.placed", payload.status(orderId, OrderStatus.PLACED)));
        invalidator.invalidateAfterCommit(productId);
        return order.toModel();
    }

    @Transactional
    public CancelOutcome cancel(String id) {
        OrderEntity order = orders.findForUpdate(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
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

    public record CancelOutcome(Order order, boolean changed) {}
}
