package dev.we13ailab.flashsale.messaging;

public record SnsProbeResponse(String id, String eventId, String topic, String orderId,
                               String status, boolean published, boolean timelineProjected,
                               boolean emailSent) {}
