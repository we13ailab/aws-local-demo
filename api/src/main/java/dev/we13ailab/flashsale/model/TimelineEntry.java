package dev.we13ailab.flashsale.model;

import java.time.Instant;

public record TimelineEntry(String eventId, String orderId, String eventType, String status,
                            String eventKey, Instant occurredAt) {}
