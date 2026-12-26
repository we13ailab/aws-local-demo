package dev.we13ailab.flashsale.model;

import java.time.Instant;

public record WorkerReceipt(String messageKey, String messageType, String orderId,
                            String status, Instant processedAt) {}
