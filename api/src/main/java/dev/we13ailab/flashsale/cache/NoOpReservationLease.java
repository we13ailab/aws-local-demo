package dev.we13ailab.flashsale.cache;

import dev.we13ailab.flashsale.model.Order;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.redis", name = "enabled", havingValue = "false")
public class NoOpReservationLease implements ReservationLease {
    @Override
    public void open(Order order) {
    }

    @Override
    public void close(String orderId) {
    }
}
