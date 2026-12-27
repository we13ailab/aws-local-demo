package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.cache.ReservationLease;
import dev.we13ailab.commerce.checkout.CheckoutCommand;
import dev.we13ailab.commerce.checkout.CheckoutPolicy;
import dev.we13ailab.commerce.checkout.CheckoutRejectedException;
import dev.we13ailab.flashsale.entity.OrderEntity;
import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.Order;
import dev.we13ailab.flashsale.ratelimit.OrderRateLimiter;
import dev.we13ailab.flashsale.repository.OrderRepository;
import dev.we13ailab.flashsale.web.CheckoutPolicyErrorMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class OrderService {
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private final OrderRepository orders;
    private final OrderTransactionService transactions;
    private final AsyncOrderAuditLogger audit;
    private final OrderRateLimiter rateLimiter;
    private final ReservationLease reservationLease;
    private final CheckoutPolicy checkoutPolicy;
    private final ObservationRegistry observations;
    private final Counter createdCounter;
    private final Counter reusedCounter;
    private final Counter rejectedCounter;
    private final Counter cancelledCounter;

    public OrderService(OrderRepository orders, OrderTransactionService transactions,
                        AsyncOrderAuditLogger audit, OrderRateLimiter rateLimiter,
                        ReservationLease reservationLease, CheckoutPolicy checkoutPolicy,
                        ObservationRegistry observations,
                        MeterRegistry meters) {
        this.orders = orders;
        this.transactions = transactions;
        this.audit = audit;
        this.rateLimiter = rateLimiter;
        this.reservationLease = reservationLease;
        this.checkoutPolicy = checkoutPolicy;
        this.observations = observations;
        this.createdCounter = Counter.builder("flashsale.orders").tag("outcome", "created").register(meters);
        this.reusedCounter = Counter.builder("flashsale.orders").tag("outcome", "reused").register(meters);
        this.rejectedCounter = Counter.builder("flashsale.orders").tag("outcome", "rejected").register(meters);
        this.cancelledCounter = Counter.builder("flashsale.orders").tag("outcome", "cancelled").register(meters);
    }

    public CreateResult create(String customerId, long productId, int quantity, String key) {
        return Observation.createNotStarted("flashsale.order.create", observations)
                .observe(() -> createObserved(customerId, productId, quantity, key));
    }

    private CreateResult createObserved(String customerId, long productId, int quantity, String key) {
        rateLimiter.check(customerId);
        Order previous = findExisting(customerId, key);
        if (previous != null) {
            reusedCounter.increment();
            return existingResult(previous, productId, quantity);
        }
        try {
            checkoutPolicy.validate(new CheckoutCommand(customerId, productId, quantity));
        } catch (CheckoutRejectedException rejection) {
            throw CheckoutPolicyErrorMapper.toApiException(rejection);
        }
        try {
            Order created = transactions.create(customerId, productId, quantity, key);
            createdCounter.increment();
            reservationLease.open(created);
            log.atInfo().addKeyValue("orderId", created.id()).log("Order placed");
            audit.record(created, "order.placed");
            return new CreateResult(created, true);
        } catch (DataIntegrityViolationException duplicate) {
            Order winner = findExisting(customerId, key);
            if (winner == null) {
                rejectedCounter.increment();
                log.atWarn().addKeyValue("idempotencyKey", key)
                        .log("Concurrent order insertion could not resolve the winning order");
                throw new ApiException(HttpStatus.CONFLICT,
                        "Idempotency key is already being processed; retry the request");
            }
            reusedCounter.increment();
            return existingResult(winner, productId, quantity);
        } catch (ApiException conflict) {
            Order winner = findExisting(customerId, key);
            if (winner != null) {
                reusedCounter.increment();
                return existingResult(winner, productId, quantity);
            }
            rejectedCounter.increment();
            throw conflict;
        }
    }

    public Order get(String id) {
        return orders.findById(id).map(OrderEntity::toModel)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    public Order getForCustomer(String id, String customerId) {
        Order order = get(id);
        if (!order.customerId().equals(customerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Order belongs to another customer");
        }
        return order;
    }

    public Order cancel(String id) {
        OrderTransactionService.CancelOutcome result = Observation
                .createNotStarted("flashsale.order.cancel", observations)
                .observe(() -> transactions.cancel(id));
        if (result.changed()) {
            cancelledCounter.increment();
            reservationLease.close(id);
            log.atInfo().addKeyValue("orderId", id).log("Order cancelled");
            audit.record(result.order(), "order.cancelled");
        }
        return result.order();
    }

    public Order cancelForCustomer(String id, String customerId) {
        OrderTransactionService.CancelOutcome result = Observation
                .createNotStarted("flashsale.order.cancel", observations)
                .observe(() -> transactions.cancel(id, customerId));
        if (result.changed()) {
            cancelledCounter.increment();
            reservationLease.close(id);
            log.atInfo().addKeyValue("orderId", id).log("Order cancelled");
            audit.record(result.order(), "order.cancelled");
        }
        return result.order();
    }

    private Order findExisting(String customerId, String key) {
        return orders.findByCustomerIdAndIdempotencyKey(customerId, key)
                .map(OrderEntity::toModel)
                .orElse(null);
    }

    private CreateResult existingResult(Order existing, long productId, int quantity) {
        if (existing.productId() != productId || existing.quantity() != quantity) {
            throw new ApiException(HttpStatus.CONFLICT, "Idempotency key was used for another order");
        }
        return new CreateResult(existing, false);
    }

    public record CreateResult(Order order, boolean created) {}
}
