package dev.we13ailab.flashsale.service;

import dev.we13ailab.flashsale.model.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class AsyncOrderAuditLogger {
    private static final Logger log = LoggerFactory.getLogger(AsyncOrderAuditLogger.class);

    @Async("applicationTaskExecutor")
    public void record(Order order, String eventType) {
        log.atInfo()
                .addKeyValue("orderId", order.id())
                .addKeyValue("eventType", eventType)
                .addKeyValue("status", order.status())
                .log("Async order audit recorded");
    }
}
