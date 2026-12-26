package dev.we13ailab.flashsale.cache;

import dev.we13ailab.flashsale.model.Order;

public interface ReservationLease {
    void open(Order order);

    void close(String orderId);
}
