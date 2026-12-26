package dev.we13ailab.flashsale.model;

import java.time.Instant;

public record Order(String id, String customerId, long productId, int quantity,
                    long unitPriceCents, OrderStatus status, Instant createdAt) {}
