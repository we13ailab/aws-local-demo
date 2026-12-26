package dev.we13ailab.flashsale.order;

import java.time.Instant;

public record Order(String id, String customerId, long productId, int quantity,
                    long unitPriceCents, String status, Instant createdAt) {}
