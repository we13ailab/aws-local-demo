package dev.we13ailab.flashsale.model;

import java.time.Instant;

public record OrderInvoice(String orderId, String bucket, String objectKey, Instant createdAt) {}
