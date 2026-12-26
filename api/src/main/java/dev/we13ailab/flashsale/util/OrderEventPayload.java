package dev.we13ailab.flashsale.util;

import dev.we13ailab.flashsale.model.OrderStatus;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class OrderEventPayload {
    private final ObjectMapper json;

    public OrderEventPayload(ObjectMapper json) {
        this.json = json;
    }

    public String status(UUID orderId, OrderStatus status) {
        return json.writeValueAsString(new OrderStatusEvent(orderId.toString(), status.name()));
    }

    private record OrderStatusEvent(String orderId, String status) {}
}
