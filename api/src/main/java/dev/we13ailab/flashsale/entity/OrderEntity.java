package dev.we13ailab.flashsale.entity;

import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.model.OrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;

@Entity
@Table(name = "orders", uniqueConstraints = @UniqueConstraint(
        name = "uq_customer_idempotency", columnNames = {"customer_id", "idempotency_key"}))
public class OrderEntity {
    @Id
    @Column(length = 36)
    private String id;

    @Column(name = "customer_id", nullable = false, length = 80)
    private String customerId;

    @Column(name = "product_id", nullable = false)
    private long productId;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "unit_price_cents", nullable = false)
    private long unitPriceCents;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private OrderStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "reservation_expires_at", nullable = false)
    private Instant reservationExpiresAt;

    protected OrderEntity() {
    }

    public static OrderEntity placed(String customerId, long productId, int quantity,
                                     long unitPriceCents, String idempotencyKey,
                                     Instant reservationExpiresAt) {
        OrderEntity order = new OrderEntity();
        order.id = UUID.randomUUID().toString();
        order.customerId = customerId;
        order.productId = productId;
        order.quantity = quantity;
        order.unitPriceCents = unitPriceCents;
        order.status = OrderStatus.PLACED;
        order.idempotencyKey = idempotencyKey;
        order.createdAt = Instant.now();
        order.reservationExpiresAt = reservationExpiresAt;
        return order;
    }

    public void confirm() {
        if (status == OrderStatus.PLACED) {
            status = OrderStatus.CONFIRMED;
        }
    }

    public void cancel() {
        if (status == OrderStatus.CANCELLED || status == OrderStatus.EXPIRED) {
            throw new ApiException(HttpStatus.CONFLICT, "Order can no longer be cancelled");
        }
        status = OrderStatus.CANCELLED;
    }

    public boolean expire() {
        if (status != OrderStatus.PLACED) {
            return false;
        }
        status = OrderStatus.EXPIRED;
        return true;
    }

    public String getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public long getProductId() {
        return productId;
    }

    public int getQuantity() {
        return quantity;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getReservationExpiresAt() {
        return reservationExpiresAt;
    }

    public Order toModel() {
        return new Order(id, customerId, productId, quantity, unitPriceCents, status, createdAt);
    }
}
