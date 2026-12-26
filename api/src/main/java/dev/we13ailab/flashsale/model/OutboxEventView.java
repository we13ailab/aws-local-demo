package dev.we13ailab.flashsale.model;

import java.time.Instant;

public record OutboxEventView(String id, String aggregateId, String eventType,
                              String payload, Instant createdAt) {}
