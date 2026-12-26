package dev.we13ailab.flashsale.model;

import java.time.Instant;

public record OrderInvoiceUrl(String orderId, String objectKey, String url, String presignedUrl,
                              long expiresInSeconds, Instant expiresAt) {}
