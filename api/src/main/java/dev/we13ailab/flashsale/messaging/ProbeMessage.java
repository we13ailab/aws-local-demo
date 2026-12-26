package dev.we13ailab.flashsale.messaging;

public record ProbeMessage(boolean probe, String correlationId, boolean fail) {}
