package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.exception.ApiException;
import dev.we13ailab.flashsale.model.TimelineEntry;
import dev.we13ailab.flashsale.repository.OrderRepository;
import dev.we13ailab.flashsale.storage.DynamoDbTimelineStore;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class OrderTimelineService {
    private final OrderRepository orders;
    private final DynamoDbTimelineStore timeline;

    public OrderTimelineService(OrderRepository orders, DynamoDbTimelineStore timeline) {
        this.orders = orders;
        this.timeline = timeline;
    }

    public List<TimelineEntry> timeline(String orderId) {
        if (!orders.existsById(orderId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Order not found");
        }
        return timeline.list(orderId);
    }
}
