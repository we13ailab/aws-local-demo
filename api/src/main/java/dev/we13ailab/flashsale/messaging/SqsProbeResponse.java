package dev.we13ailab.flashsale.messaging;

import java.time.Instant;

public record SqsProbeResponse(String id, String correlationId, String queue,
                               boolean sent, boolean received, String messageType,
                               Instant processedAt) {}
