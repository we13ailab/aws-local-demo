package dev.we13ailab.flashsale.messaging;

public record StatusEventMessage(String eventId, String eventType, String orderId,
                                 String status, long occurredAtMillis) {}
