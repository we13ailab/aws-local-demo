package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.model.TimelineEntry;
import dev.we13ailab.flashsale.storage.DynamoDbTimelineStore;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class OrderTimelineService {
    private final OrderService orders;
    private final DynamoDbTimelineStore timeline;

    public OrderTimelineService(OrderService orders, DynamoDbTimelineStore timeline) {
        this.orders = orders;
        this.timeline = timeline;
    }

    public List<TimelineEntry> timeline(String orderId) {
        orders.get(orderId);
        return timeline.list(orderId);
    }

    public List<TimelineEntry> timelineForCustomer(String orderId, String customerId) {
        orders.getForCustomer(orderId, customerId);
        return timeline.list(orderId);
    }
}
